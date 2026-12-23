package com.gym.app

import androidx.compose.runtime.mutableStateListOf
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.gym.app.state.Gyms
import com.gym.app.state.OwnExercises
import com.gym.app.state.Recipes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.gym.app.state.EmomTimer
import com.gym.app.state.emomSetsForAll
import com.gym.app.state.RestTimer
import com.gym.app.state.VmContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface Screen {
    data object Home : Screen
    data class EditPlan(val planId: String?) : Screen
    data class Workout(val workoutId: String) : Screen
    data object Gyms : Screen
    data object Settings : Screen
    /** [variant]: the grip / side / hold to open on (see [ProgressPoint.variant]), or the latest. */
    data class Progress(val exerciseKey: String, val variant: String? = null) : Screen
    /** Progress → Muscle balance; [both] starts on "Both of us". */
    data class MuscleBalance(val both: Boolean) : Screen
}

data class Session(
    val loading: Boolean = true,
    /** null once loaded means signed out. */
    val uid: String? = null,
    val profile: UserProfile? = null,
)

/** A snackbar message with an Undo button. */
class UndoNotice(val text: String, val undo: () -> Unit)

/** Wraps a nullable result so `null` from collectAsState can mean "still loading". */
data class Found<T>(val value: T?)

private const val HISTORY_PAGE = 30

@OptIn(ExperimentalCoroutinesApi::class)
class GymViewModel(private val repo: GymRepository = GymRepository()) : ViewModel() {

    val message = MutableStateFlow<String?>(null)
    /** Something just removed that can be put back (shown as a snackbar with Undo). */
    val undoNotice = MutableStateFlow<UndoNotice?>(null)
    val busy = MutableStateFlow(false)
    val stack = mutableStateListOf<Screen>(Screen.Home)

    val session: StateFlow<Session> = repo.authState.distinctUntilChanged().flatMapLatest { u ->
        if (u == null) flowOf(Session(loading = false))
        else repo.profile(u).map { Session(loading = false, uid = u, profile = it) }
            .catch { e -> message.value = friendlyError(e); emit(Session(loading = false, uid = u)) }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, Session())

    val uid: String get() = session.value.uid.orEmpty()

    /** Pre-fills the name box when setting up a pair. */
    fun googleDisplayName(): String = repo.googleDisplayName().substringBefore(' ')

    fun googleEmail(): String = repo.googleEmail()

    // ---- sign-in ----

    fun signInWithGoogle(googleAuth: GoogleAuth) = busyTask {
        val tokens = googleAuth.signIn() ?: return@busyTask // user backed out of the picker
        repo.signInWithGoogle(tokens)
    }

    /** Waiting to hear that everything is saved, before signing out. */
    val signingOut = MutableStateFlow(false)

    fun signOut(googleAuth: GoogleAuth, platform: AppPlatform) {
        val profile = session.value.profile
        busyTask {
            // Signing out clears this phone's copy, and with it any sets not sent yet.
            signingOut.value = true
            val saved = try { profile == null || repo.allSaved(profile) } finally { signingOut.value = false }
            if (!saved) {
                message.value = t("Not signed out: some changes may not be saved to your account yet. Connect to the internet and try again.")
                return@busyTask
            }
            stack.clear(); stack.add(Screen.Home)
            googleAuth.signOut()
            repo.signOut()
            platform.clearLocalDataAndRestart()
        }
    }

    private val pid: Flow<String?> = session.map { it.profile?.partnershipId }.distinctUntilChanged()
    private val currentPid: String get() = session.value.profile?.partnershipId.orEmpty()
    private val ctx = VmContext(viewModelScope, repo, message, pid) { currentPid }

    val partnership: StateFlow<Partnership?> = ctx.perPair(null) { repo.partnership(it) }

    /**
     * Fills in remembered weights and bests that a faulty save wiped (fixed in Dec 2026), once per
     * pair on this phone: reading every progress record costs more as history grows. Marked done only
     * after it ran (nothing stored yet, e.g. offline on a fresh install, tries again next launch).
     */
    fun repairMemoryOnce(platform: AppPlatform) {
        val pid = currentPid.takeIf { it.isNotEmpty() } ?: return
        val done = MEMORY_REPAIRED + pid
        if (platform.loadSetting(done) != null) return
        viewModelScope.launch {
            runCatching {
                val stored = repo.getLastWeights(pid)
                if (stored.isEmpty()) return@launch
                val points = repo.getProgress(pid)
                val missing = stored.mapValues { (member, lw) -> missingMemory(lw, points, member) }
                    .filterValues { it.weights.isNotEmpty() || it.best.isNotEmpty() }
                repo.addToLastWeights(pid, missing)
            }.onSuccess { platform.saveSetting(done, "1") }
        }
    }

    val plans: StateFlow<List<Plan>> = ctx.perPair(emptyList()) { repo.plans(it) }

    // The parts with their own files (see the state package).
    val gyms = Gyms(ctx, partnership)
    val rest = RestTimer(ctx) { session.value.profile }
    val emom = EmomTimer()
    val ownExercises = OwnExercises(ctx)
    val recipes = Recipes(ctx, { uid }) { undoNotice.value = it }

    /** Home's selected tab (0 Plans, 1 History, 2 Progress, 3 Recipes); kept while you visit other screens. */
    var homeTab by mutableIntStateOf(0)

    /** The Saved tab is showing warm-ups (not recipes); kept while you visit other screens. */
    var savedShowsWarmUps by mutableStateOf(false)

    /** A link shared into Gym from another app, until it's saved as a recipe or warm-up (or dismissed). */
    val sharedLink = MutableStateFlow<String?>(null)

    /** Back to Home on the Saved tab (after sharing a link into the app). */
    fun showRecipes() {
        stack.clear(); stack.add(Screen.Home)
        homeTab = 3
    }

    /** How many recent workouts to keep in sync; History's "Show older" raises it. */
    val historyLimit = MutableStateFlow(HISTORY_PAGE)

    val workouts: StateFlow<List<Workout>> = combine(pid, historyLimit) { p, n -> p to n }
        .distinctUntilChanged()
        .flatMapLatest { (p, n) -> if (p == null) flowOf(emptyList()) else with(ctx) { repo.workouts(p, n).safe(emptyList()) } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    fun showOlderWorkouts() {
        historyLimit.value += HISTORY_PAGE
    }

    private val lastWeights: StateFlow<Map<String, LastWeights>> = ctx.perPair(emptyMap()) { repo.lastWeights(it) }

    private val machineNotes: StateFlow<Map<String, Map<String, String>>> = ctx.perPair(emptyMap()) { repo.machineNotes(it) }

    /** Remembered weights, "Last time" and machine notes; the UI collects it so it updates live. */
    val memory: StateFlow<WeightMemory> = combine(lastWeights, partnership, machineNotes, ownExercises.list) { lw, pair, notes, own ->
        WeightMemory(lw, pair?.homeGymId ?: HOME_GYM_ID, notes, pair?.machineLinks.orEmpty(), freeWeightCheck(own))
    }.stateIn(viewModelScope, SharingStarted.Eagerly, WeightMemory(emptyMap(), HOME_GYM_ID))

    /** Saves [member]'s machine note for this exercise/gym/brand; blank text removes it. */
    fun saveNote(member: String, workout: Workout, ex: WorkoutExercise, text: String) {
        val pid = currentPid
        val key = memory.value.noteKey(workout, ex)
        val current = machineNotes.value[member].orEmpty()
        val clean = text.trim().take(120)
        val updated = if (clean.isEmpty()) current - key else current + (key to clean)
        if (updated == current) return
        task { repo.saveMachineNotes(pid, member, updated) }
    }

    /** Me first, then my partner (if they've joined). */
    fun members(): List<String> {
        val others = partnership.value?.members.orEmpty().filter { it != uid }
        return listOf(uid) + others
    }

    /** The people in [workout] (me first): both of us, or just one for a "Just me" workout. */
    fun members(workout: Workout): List<String> = workout.peopleIn(members())

    fun hasPartner(): Boolean = members().size > 1

    /** Who [solo] leaves in a new workout: just me, or empty = both of us. */
    private fun peopleFor(solo: Boolean): List<String> = if (solo && hasPartner()) listOf(uid) else emptyList()

    /** The running workout I'm in (my own "Just me" one, or one we're doing together). */
    fun myActive(workouts: List<Workout>): Workout? = workouts.firstOrNull { it.finishedAt == null && it.includes(uid) }

    /** My partner's running "Just me" workout, which I could join. */
    fun partnerSolo(workouts: List<Workout>): Workout? = workouts.firstOrNull { it.finishedAt == null && !it.includes(uid) }

    fun nameOf(memberUid: String): String =
        partnership.value?.names?.get(memberUid)?.takeIf { it.isNotBlank() }
            ?: if (memberUid == uid) "You" else "Partner"

    // ---- navigation ----

    fun navigate(screen: Screen) {
        stack.add(screen)
    }

    fun back() {
        if (stack.size > 1) stack.removeAt(stack.lastIndex)
    }

    fun clearMessage() {
        message.value = null
    }

    // ---- pairing ----

    fun createPair(name: String) = busyTask {
        // The write runs in the background: offline it waits for the server, but the app moves on
        // straight away from the local copy (the profile now names the new pair).
        val create = repo.preparePartnership(uid, name.trim())
        task { create() }
    }

    fun joinPair(name: String, code: String) = busyTask {
        repo.joinPartnership(uid, name.trim(), code)?.let { message.value = it }
    }

    /** Changes your display name for both of you. */
    fun renameSelf(name: String) {
        val clean = name.trim().take(24)
        val profile = session.value.profile ?: return
        if (clean.isEmpty() || clean == profile.name) return
        task { repo.renameSelf(uid, clean, profile) }
    }

    fun leavePair() {
        val profile = session.value.profile ?: return
        stack.clear(); stack.add(Screen.Home)
        task { repo.leavePartnership(uid, profile) }
    }

    // ---- plans ----

    fun savePlan(plan: Plan) {
        val pid = currentPid
        task { repo.savePlan(pid, plan) }
        back()
    }

    /** Saves a copy of [plan] ("Push day (copy)") with fresh ids. */
    fun duplicatePlan(plan: Plan) {
        val pid = currentPid
        val copy = plan.copy(
            id = newId(),
            name = (plan.name + " (copy)").take(40),
            exercises = plan.exercises.map { it.copy(id = newId()) },
            updatedAt = nowMillis(),
        )
        task { repo.savePlan(pid, copy) }
        message.value = "Copied as \"${copy.name}\""
    }

    /**
     * A plan for the muscles trained least in the last 8 weeks, by me or by both of us ([both]).
     * Warm-up and cool-down come from the latest workout that had one. Null without any history.
     * [chosen]: build it around these muscles instead, with their partner muscles when [withPartner].
     */
    fun planSuggestion(
        points: List<ProgressPoint>,
        both: Boolean,
        variant: Int,
        chosen: Collection<Muscle> = emptyList(),
        withPartner: Boolean = true,
    ): PlanSuggestion? {
        val who = if (both) members() else listOf(uid)
        val past = workouts.value.filter { it.finishedAt != null && who.all { m -> it.includes(m) } }
        return suggestPlan(
            points = points,
            members = who,
            now = nowMillis(),
            own = ownExercises.list.value.map { it.toCatalog() },
            sets = defaultSets(),
            reps = defaultReps(),
            warmUp = past.firstOrNull { !it.warmUp.isEmpty }?.warmUp ?: Circuit(),
            mobility = past.firstOrNull { !it.mobility.isEmpty }?.mobility ?: Circuit(),
            variant = variant,
            chosen = chosen,
            withPartner = withPartner,
        )?.let { it.copy(plan = withUsualSetups(it.plan, points, homeGymId())) }
    }

    /** Quick start's days ([yourDays]) for me, ordered like Suggest a plan would pick them ([rankDays]). */
    fun rankedDays(days: List<TrainingDay>, points: List<ProgressPoint>): List<RankedDay> {
        val own = ownExercises.list.value.map { it.toCatalog() }
        return rankDays(
            days, points, listOf(uid), nowMillis(),
            own = own.associate { exerciseKey(it.name) to it.muscle },
            ownAlso = own.mapNotNull { e -> e.alsoWorks?.let { exerciseKey(e.name) to it } }.toMap(),
        )
    }

    /** A name for a plan with these exercises ([planNameFor]), not clashing with my other plans. */
    fun planName(exerciseNames: List<String>, planId: String?): String = planNameFor(
        exerciseNames,
        own = ownExercises.list.value.associate { exerciseKey(it.name) to it.toCatalog().muscle },
        taken = plans.value.filter { it.id != planId }.map { it.name },
    )

    /** Saves a suggested plan to the Plans list (it stays on Home, unlike [savePlan]). */
    fun saveSuggestedPlan(plan: Plan) {
        val pid = currentPid
        task { repo.savePlan(pid, plan.copy(updatedAt = nowMillis())) }
        message.value = "Saved \"${plan.name}\" to your plans"
    }

    fun deletePlan(planId: String) {
        val pid = currentPid
        task { repo.deletePlan(pid, planId) }
        back()
    }

    // ---- default sets × reps for newly added exercises ----

    fun defaultSets(): Int = partnership.value?.defaultSets ?: 3
    fun defaultReps(): Int = partnership.value?.defaultReps ?: 10

    fun setDefaultSetsReps(sets: Int, reps: Int) {
        val pid = currentPid
        task { repo.setDefaultSetsReps(pid, sets.coerceIn(1, 10), reps.coerceIn(1, 50)) }
    }

    fun homeGymId(): String = gyms.homeId()

    fun gymName(id: String?): String = gyms.name(id)

    /** Where this exercise was actually done. */
    fun gymOf(workout: Workout, exercise: WorkoutExercise): String = memory.value.gymOf(workout, exercise)

    // ---- last weights: see WeightMemory ----

    private fun newSets(workout: Workout, ex: WorkoutExercise, members: List<String>): List<WorkoutSet> =
        memory.value.newSets(workout, ex, members, uid, nowMillis(), ::newId)

    private fun refillSets(before: Workout, after: Workout, sets: List<WorkoutSet>): List<WorkoutSet> =
        memory.value.refill(before, after, sets, uid, nowMillis())

    // ---- workouts ----

    private var justStarted: String? = null

    /**
     * Writes go through Firestore's local cache, so we navigate straight away; the suspend call only
     * returns once the server confirms (which may be much later in a gym basement).
     */
    fun startWorkout(plan: Plan?, gymId: String = homeGymId(), solo: Boolean = false, saved: Boolean = true) {
        val pid = currentPid
        val workout = Workout(
            id = newId(),
            planId = plan?.id?.takeIf { saved },
            name = plan?.name ?: DEFAULT_WORKOUT_NAME,
            gymId = gymId,
            exercises = plan?.exercises.orEmpty().map {
                WorkoutExercise(
                    id = newId(), name = it.name, targetSets = it.sets, targetReps = it.reps,
                    brand = it.brand?.takeIf { b -> gyms.byId(gymId)?.brands?.contains(b) != false },
                    oneSide = it.oneSide,
                    hold = it.hold,
                    grip = it.grip,
                    emomSeconds = it.emomSeconds,
                    circuitId = it.circuitId,
                )
            },
            startedAt = nowMillis(),
            warmUp = plan?.warmUp ?: Circuit(),
            mobility = plan?.mobility ?: Circuit(),
            people = peopleFor(solo),
        )
        justStarted = workout.id
        val members = members(workout)
        val sets = workout.exercises.flatMap { newSets(workout, it, members) }
        task { repo.saveWorkoutAndSets(pid, workout, sets) }
        navigate(Screen.Workout(workout.id))
    }

    /** Starts a suggested plan without saving it, set up as you usually do each exercise at [gymId]. */
    fun startSuggested(plan: Plan, points: List<ProgressPoint>, gymId: String, solo: Boolean) =
        startWorkout(withUsualSetups(plan, points, gymId), gymId, solo, saved = false)

    private fun withUsualSetups(plan: Plan, points: List<ProgressPoint>, gymId: String): Plan =
        plan.withUsualSetups(points, gymId, uid, gyms.byId(gymId)?.brands.orEmpty(), ::isFreeWeight)

    /** Whether my last finished workout was a "Just me" one: what the start dialog offers first. */
    fun trainedSoloLast(): Boolean = workouts.value.firstOrNull { it.finishedAt != null && it.includes(uid) }?.isSolo ?: false

    /** Starts a new workout with the same exercises as [source] (e.g. "repeat last workout"). */
    fun repeatWorkout(source: Workout, gymId: String = source.gymId ?: homeGymId(), solo: Boolean = false) {
        val pid = currentPid
        val workout = repeatOf(source, newId(), gymId, gyms.byId(gymId), nowMillis(), peopleFor(solo), ::newId)
        justStarted = workout.id
        val members = members(workout)
        val sets = workout.exercises.flatMap { newSets(workout, it, members) }
        task { repo.saveWorkoutAndSets(pid, workout, sets) }
        stack.clear(); stack.add(Screen.Home)
        navigate(Screen.Workout(workout.id))
    }

    fun workout(wid: String): Flow<Found<Workout>> =
        with(ctx) {
            repo.workout(currentPid, wid).map { Found(it) }
                // The brand-new workout may not be in the local cache for the very first snapshot.
                .filter { it.value != null || wid != justStarted }
                // Once it's there, a later "gone" is real (e.g. your partner discarded it).
                .onEach { if (it.value != null && wid == justStarted) justStarted = null }
                .safe(Found(null))
        }

    fun sets(wid: String): Flow<List<WorkoutSet>> = with(ctx) { repo.sets(currentPid, wid).safe(emptyList()) }

    /** Saves what changed from [before] to [after] in a set (only those fields, see [GymRepository.updateSetFields]). */
    fun updateSet(wid: String, before: WorkoutSet, after: WorkoutSet) {
        if (after == before) return
        val pid = currentPid
        val me = uid
        val now = nowMillis()
        task {
            repo.updateSetFields(pid, wid, after.id) {
                if (after.weight != before.weight) "weight" to after.weight
                if (after.reps != before.reps) "reps" to after.reps
                if (after.done != before.done) "done" to after.done
                if (after.warmUp != before.warmUp) "warmUp" to after.warmUp
                if (after.order != before.order) "order" to after.order
                "updatedBy" to me
                "updatedAt" to now
            }
        }
    }

    fun addSet(workout: Workout, exercise: WorkoutExercise, member: String, existing: List<WorkoutSet>) {
        val pid = currentPid
        val last = existing.filter { !it.warmUp }.maxByOrNull { it.order }
        val set = WorkoutSet(
            id = newId(),
            exerciseId = exercise.id,
            uid = member,
            order = (last?.order ?: -1) + 1,
            weight = last?.weight ?: memory.value.weight(member, workout, exercise),
            reps = last?.reps ?: exercise.targetReps,
            updatedBy = uid,
            updatedAt = nowMillis(),
        )
        task { repo.saveSet(pid, workout.id, set) }
    }

    /**
     * Adds a warm-up set for [member] after their other warm-ups (so before the working sets): like
     * the last warm-up, or the first one at half the working weight (to 2.5 kg) for 10 reps.
     */
    fun addWarmUpSet(workout: Workout, exercise: WorkoutExercise, member: String, existing: List<WorkoutSet>) {
        val pid = currentPid
        val set = newWarmUpSet(existing, exercise, member, newId(), uid, nowMillis()) { memory.value.weight(member, workout, exercise) }
        task { repo.saveSet(pid, workout.id, set) }
    }

    /** Makes [set] a warm-up (moved after the other warm-ups) or a working set again (moved to the end). */
    fun setWarmUp(wid: String, set: WorkoutSet, warmUp: Boolean, existing: List<WorkoutSet>) {
        if (set.warmUp == warmUp) return
        updateSet(wid, set, set.copy(warmUp = warmUp, order = orderFor(warmUp, existing.filter { it.id != set.id })))
    }

    /** Adds [by] rounds to the running EMOM, and everyone's sets to match. */
    fun extendEmom(workout: Workout, sets: List<WorkoutSet>, by: Int) {
        val running = emom.running.value ?: return
        val exercise = workout.exercises.firstOrNull { it.id == running.exerciseId } ?: return
        emom.extend(by)
        val rounds = emom.running.value?.rounds ?: return
        topUpSets(workout, exercise, sets, rounds)
        if (exercise.targetSets < rounds) setEmom(workout, exercise.id, exercise.emomSeconds, rounds)
    }

    /**
     * Adds everyone's working sets of [exercise] until each has [count] (an EMOM's rounds, and the
     * timer runs on one phone), like their last one; never removes any. With [reps], unticked sets
     * (and the new ones) are set to that many.
     */
    fun topUpSets(workout: Workout, exercise: WorkoutExercise, sets: List<WorkoutSet>, count: Int, reps: Int? = null) {
        val pid = currentPid
        val plan = emomSetsForAll(sets, members(workout), count, reps, exercise, uid, nowMillis(), ::newId, ramp = { m ->
            // Being turned on right now counts as an EMOM too.
            memory.value.ramp(m, workout, exercise.copy(emomSeconds = exercise.emomSeconds ?: 60))
        }) { m -> memory.value.weight(m, workout, exercise) }
        plan.changed.forEach { (before, after) -> updateSet(workout.id, before, after) }
        if (plan.added.isNotEmpty()) task { repo.saveSets(pid, workout.id, plan.added) }
    }

    /** Removes a set; one with anything entered can be put back with Undo. */
    fun removeSet(wid: String, set: WorkoutSet) {
        val pid = currentPid
        task { repo.deleteSet(pid, wid, set.id) }
        if (set.weight != null || set.done) {
            val what = if (set.warmUp) t("{0}'s warm-up set removed", nameOf(set.uid)) else t("{0}'s set {1} removed", nameOf(set.uid), set.order + 1)
            undoNotice.value = UndoNotice(what) {
                task { repo.saveSet(pid, wid, set) }
            }
        }
    }

    /**
     * Adds exercises to a workout. [setups]: the past setup (grip, type, brand) to copy for each,
     * by [exerciseKey], so it matches its history and fills last time's weights.
     */
    fun addExercises(workout: Workout, names: List<String>, setups: Map<String, PastSetup> = emptyMap()) {
        if (names.isEmpty()) return
        val pid = currentPid
        val gymId = workout.gymId ?: homeGymId()
        val brandsHere = gyms.byId(gymId)?.brands.orEmpty()
        val exercises = names.map {
            val plain = WorkoutExercise(id = newId(), name = it.trim(), targetSets = defaultSets(), targetReps = defaultReps())
            setups[exerciseKey(it)]?.let { s -> plain.withSetup(s, gymId, brandsHere) } ?: plain
        }
        val updated = workout.copy(exercises = workout.exercises + exercises)
        val members = members(workout)
        val sets = exercises.flatMap { newSets(updated, it, members) }
        task { repo.addExercisesToWorkout(pid, workout.id, exercises, sets) }
    }

    /**
     * Adds [exercise] again right after itself with another [grip] (e.g. a wide-grip round after the
     * narrow one), same setup otherwise. Its weights are remembered apart, so it starts from that
     * grip's last weight.
     */
    fun addGripVariant(workout: Workout, exercise: WorkoutExercise, grip: String) {
        val copy = exercise.copy(id = newId(), grip = grip.trim().takeIf { it.isNotEmpty() })
        val sets = newSets(workout.copy(exercises = workout.exercises + copy), copy, members(workout))
        editExercises(workout.id, sets) { list ->
            val at = list.indexOfFirst { it.id == exercise.id }.let { if (it < 0) list.size else it + 1 }
            list.toMutableList().apply { add(at, copy) }
        }
    }

    /**
     * Changes a workout's exercise list as it is on the server now (re-read first), not as this
     * screen last showed it, so an exercise the other phone just added isn't dropped. Writes [sets]
     * and deletes [deleteSetIds] in the same batch.
     */
    private fun editExercises(
        wid: String,
        sets: List<WorkoutSet> = emptyList(),
        deleteSetIds: List<String> = emptyList(),
        extra: dev.gitlive.firebase.firestore.FieldsAndValuesUpdateDSL.() -> Unit = {},
        change: (List<WorkoutExercise>) -> List<WorkoutExercise>,
    ) {
        val pid = currentPid
        task {
            val current = repo.getWorkout(pid, wid) ?: return@task
            val list = change(current.exercises)
            if (list == current.exercises && sets.isEmpty() && deleteSetIds.isEmpty()) return@task
            repo.updateWorkout(pid, wid, sets, deleteSetIds) {
                exercises(list)
                extra()
            }
        }
    }

    /**
     * Adds [member] to a "Just me" workout (joining your partner's, or adding them to yours), with
     * sets for every exercise pre-filled from their remembered weights. Afterwards it's a workout
     * for both of you.
     */
    fun joinWorkout(workout: Workout, member: String = uid) {
        if (workout.includes(member)) return
        val pid = currentPid
        val updated = workout.copy(people = emptyList())
        val sets = workout.exercises.flatMap { newSets(updated, it, listOf(member)) }
        task { repo.updateWorkout(pid, workout.id, sets = sets) { "people" to emptyList<String>() } }
    }

    /** Changes where the whole workout happened. Exercises with their own gym keep it. */
    fun changeWorkoutGym(workout: Workout, sets: List<WorkoutSet>, gymId: String) {
        if (gymId == (workout.gymId ?: homeGymId())) return
        val newGym = gyms.byId(gymId)
        val updated = workout.copy(
            gymId = gymId,
            // A brand the new gym doesn't have can't have been used there.
            exercises = workout.exercises.map { ex ->
                if (ex.gymId == null && ex.brand != null && newGym != null && ex.brand !in newGym.brands) ex.copy(brand = null) else ex
            },
        )
        val refilled = refillSets(workout, updated, sets)
        // Brands cleared on the list as it is now (an exercise added meanwhile is kept).
        val cleared = updated.exercises.filter { e -> workout.exercises.first { it.id == e.id }.brand != e.brand }.map { it.id }.toSet()
        editExercises(workout.id, refilled, extra = { "gymId" to gymId }) { list ->
            list.map { if (it.id in cleared) it.copy(brand = null) else it }
        }
    }

    /**
     * Sets one exercise's gym (null = same as the workout), machine brand, whether it's done one
     * side at a time or as a timed hold, and its grip or handle.
     */
    fun changeExerciseSetup(
        workout: Workout,
        sets: List<WorkoutSet>,
        exerciseId: String,
        gymId: String?,
        brand: String?,
        oneSide: Boolean,
        grip: String?,
        hold: Boolean = false,
        /** "Same machine as": link to this setup at another gym, or unlink ([unlink]); null = unchanged. */
        linkTo: String? = null,
        unlink: Boolean = false,
    ) {
        val workoutGym = workout.gymId ?: homeGymId()
        val updated = workout.copy(
            exercises = workout.exercises.map {
                if (it.id == exerciseId) {
                    it.copy(
                        gymId = gymId?.takeIf { g -> g != workoutGym },
                        brand = brand,
                        oneSide = oneSide,
                        hold = hold,
                        grip = grip?.trim()?.takeIf { g -> g.isNotEmpty() },
                    )
                } else it
            },
        )
        val changed = updated.exercises.first { it.id == exerciseId }
        val links = machineLinks()
        val key = weightKeys(changed.name, gymOf(updated, changed), changed.brand, changed.oneSide, changed.grip, changed.hold).first()
        val newLinks = if (linkTo != null || unlink) linkSetup(links, key, linkTo) else links
        if (updated == workout && newLinks == links) return
        // Linked just now: the sets fill from the other gym's weights straight away.
        val before = memory.value
        val refilled = before.relinked(newLinks).refill(workout, updated, sets.filter { it.exerciseId == exerciseId }, uid, nowMillis(), previous = before)
        if (newLinks != links) {
            val pid = currentPid
            task { repo.setMachineLinks(pid, newLinks) }
            message.value = if (linkTo != null) "Linked as the same machine" else "Unlinked"
        }
        editExercises(workout.id, refilled) { list -> list.map { if (it.id == exerciseId) changed else it } }
    }

    /**
     * Finishes the workout: remembers each person's weights and sets for this gym + brand, saves
     * progress records for the charts, and marks new personal bests on the workout.
     */
    fun finishWorkout(workout: Workout, sets: List<WorkoutSet>) {
        val pid = currentPid
        val now = nowMillis()
        task {
            // Re-read the workout and its sets, so a partner's last-second exercise or edit counts
            // (falls back to what's on screen), and a workout already finished isn't finished again.
            val current = runCatching { repo.getWorkout(pid, workout.id) }.getOrNull() ?: workout
            if (current.finishedAt != null) return@task
            val fresh = runCatching { repo.getSets(pid, workout.id) }.getOrNull()?.takeIf { it.isNotEmpty() } ?: sets
            val mem = memory.value
            val result = mem.finish(current, fresh, now)
            // A quick workout (no plan) still called "Workout" is named after what was trained ("Back & Biceps").
            val name = if (current.planId == null && current.name == DEFAULT_WORKOUT_NAME) {
                autoWorkoutName(current, fresh, ownExercises.list.value.associate { exerciseKey(it.name) to it.toCatalog().muscle }) ?: current.name
            } else current.name
            val finished = current.copy(finishedAt = now, prs = result.prs, name = name)
            val changes = result.memory.mapValues { (member, after) -> after.changesSince(mem.lastWeightsOf(member)) }
            repo.finishWorkout(pid, finished, changes, result.progress)
        }
        rest.stop() // no point resting after the last set
        emom.stopFor(workout.id)
        back()
    }

    /**
     * After a finished workout was corrected (sets, exercises): works out its charts, personal bests,
     * "Last time" and pre-filled weights again, and saves whatever changed.
     */
    fun refreshFinished(workoutId: String) {
        val pid = currentPid
        task {
            val workout = repo.getWorkout(pid, workoutId)?.takeIf { it.finishedAt != null } ?: return@task
            val sets = repo.getSets(pid, workoutId)
            val all = repo.getProgress(pid)
            // From the remembered weights as stored now, since the whole record is rewritten.
            val r = freshMemory(pid).refinish(workout, sets, all)
            val oldPoints = all.filter { it.workoutId == workoutId }.associateBy { it.id }
            val upserts = r.upserts.filter { oldPoints[it.id] != it }
            if (upserts.isEmpty() && r.deleteIds.isEmpty() && r.memory.isEmpty() && r.prs == workout.prs) return@task
            repo.refinishWorkout(pid, workoutId, r.prs, r.memory, upserts, r.deleteIds)
        }
    }

    /** Remembered weights read from Firestore just now (not the live copy, which may lag). */
    private suspend fun freshMemory(pid: String) =
        WeightMemory(repo.getLastWeights(pid), partnership.value?.homeGymId ?: HOME_GYM_ID, links = machineLinks(), freeWeight = freeWeightCheck(ownExercises.list.value))

    /** All progress records for the pair (oldest first), for the Progress tab and charts. */
    // Only listened to while the Progress tab or a chart is on screen (it grows with every workout).
    val progress: StateFlow<List<ProgressPoint>> =
        ctx.perPair(emptyList(), SharingStarted.WhileSubscribed(5_000)) { repo.progress(it) }

    /** [progress] with the same machine at different gyms merged (for the Progress tab and charts). */
    val linkedProgress: StateFlow<List<ProgressPoint>> = combine(progress, partnership, ownExercises.list) { points, pair, own ->
        points.withLinks(pair?.machineLinks.orEmpty(), freeWeightCheck(own))
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Free weights are shared across gyms (catalogue equipment, or your own exercise's). */
    private fun freeWeightCheck(own: List<CustomExercise>): (String) -> Boolean {
        val equipment = own.associate { exerciseKey(it.name) to it.toCatalog().equipment }
        return { isFreeWeight(it, equipment) }
    }

    fun isFreeWeight(name: String): Boolean = freeWeightCheck(ownExercises.list.value)(name)

    /** Other gyms where this exercise's machine is linked as the same one ("Evo Oerlikon"), or null. */
    fun linkedGyms(workout: Workout, ex: WorkoutExercise): String? {
        val gym = gymOf(workout, ex)
        val key = weightKeys(ex.name, gym, ex.brand, ex.oneSide, ex.grip, ex.hold).first()
        return sameMachine(key, machineLinks()).map { it.split("@").getOrNull(1) }.filterNotNull()
            .filter { it != gym }.distinct().map { gymName(it) }.ifEmpty { null }?.joinToString(", ")
    }

    fun machineLinks(): Map<String, String> = partnership.value?.machineLinks.orEmpty()

    /** Marks [keys] (setups of one exercise) as the same machine, replacing the group [old]; fewer than two unlinks. */
    fun linkMachines(old: Collection<String>, keys: Collection<String>) {
        val pid = currentPid
        val links = relinkMachines(machineLinks(), old, keys)
        task { repo.setMachineLinks(pid, links) }
        message.value = if (keys.size >= 2) "Linked as the same machine" else "Unlinked"
    }

    /** Throws a running workout away without remembering anything from it; Undo brings it back. */
    fun discardWorkout(workout: Workout, sets: List<WorkoutSet>) {
        val pid = currentPid
        deleteWorkout(workout.id)
        rest.stop() // nothing left to rest for
        undoNotice.value = UndoNotice(t("Workout discarded")) {
            justStarted = workout.id
            task { repo.saveWorkoutAndSets(pid, workout, sets) }
            stack.clear(); stack.add(Screen.Home)
            navigate(Screen.Workout(workout.id))
        }
    }

    /** Saves a workout's warm-up ([warmUp] true) or cool-down, e.g. moves added or minutes logged mid-workout. */
    fun updateCircuit(workout: Workout, warmUp: Boolean, circuit: Circuit) {
        val pid = currentPid
        task { repo.updateWorkout(pid, workout.id) { (if (warmUp) "warmUp" else "mobility").to(Circuit.serializer(), circuit) } }
    }

    /** Watch sessions I've waved away as not part of a workout (start times), until the app closes. */
    var dismissedCardio by mutableStateOf(emptySet<Long>())

    /** Fills warm-up/cool-down minutes (and my watch's figures) from matched watch sessions. */
    fun fillCardio(workout: Workout, fills: List<CardioFill>) {
        var warmUp = workout.warmUp
        var coolDown = workout.mobility
        for (f in fills) {
            val stats = f.session.stats?.copy(uid = uid)
            if (f.warmUp) warmUp = warmUp.withMinutes(f.move, f.session.minutes, stats)
            else coolDown = coolDown.withMinutes(f.move, f.session.minutes, stats)
        }
        if (warmUp != workout.warmUp) updateCircuit(workout, true, warmUp)
        if (coolDown != workout.mobility) updateCircuit(workout, false, coolDown)
    }

    /** Adds a watch session that had no matching move as a new warm-up or cool-down move. */
    fun addCardio(workout: Workout, extra: CardioExtra) {
        val name = extra.session.cardio ?: return
        val circuit = if (extra.warmUp) workout.warmUp else workout.mobility
        val added = circuit.copy(exercises = circuit.exercises + name)
            .withMinutes(name, extra.session.minutes, extra.session.stats?.copy(uid = uid))
        updateCircuit(workout, extra.warmUp, added)
    }

    /** Saves my watch's calories and heart rate for the whole workout. */
    fun saveWorkoutHealth(workout: Workout, stats: HealthStats) {
        val pid = currentPid
        val me = uid
        task { repo.updateWorkout(pid, workout.id) { "health.$me".to(HealthStats.serializer(), stats.copy(uid = me)) } }
    }

    fun renameWorkout(workout: Workout, name: String) {
        val clean = name.trim().take(40)
        if (clean.isEmpty() || clean == workout.name) return
        val pid = currentPid
        task { repo.updateWorkout(pid, workout.id) { "name" to clean } }
    }

    /** Removes an exercise and all its sets (both people's) from the workout; Undo puts it back. */
    /**
     * Swaps an exercise logged under the wrong name for [name]: its sets, setup and circuit stay.
     * In a finished workout, charts and bests move over when the workout is closed ([refreshFinished]).
     */
    fun swapExercise(workout: Workout, exerciseId: String, name: String) {
        if (workout.exercises.none { it.id == exerciseId }) return
        editExercises(workout.id) { list -> swapName(list, exerciseId, name) }
    }

    fun removeExercise(workout: Workout, exerciseId: String, sets: List<WorkoutSet>) {
        val pid = currentPid
        val index = workout.exercises.indexOfFirst { it.id == exerciseId }
        val exercise = workout.exercises.getOrNull(index) ?: return
        val removedSets = sets.filter { it.exerciseId == exerciseId }
        editExercises(workout.id, deleteSetIds = removedSets.map { it.id }) { list -> list.filter { it.id != exerciseId } }
        undoNotice.value = UndoNotice(t("{0} removed", exercise.name)) {
            task {
                // Re-insert into the workout as it is now (your partner may have changed it since).
                val current = repo.getWorkout(pid, workout.id) ?: return@task
                if (current.exercises.any { it.id == exerciseId }) return@task
                val list = current.exercises.toMutableList().apply { add(index.coerceAtMost(size), exercise) }
                repo.updateWorkout(pid, workout.id, sets = removedSets) { exercises(list) }
            }
        }
    }

    /** Sets an exercise's EMOM interval (null = off), kept on the workout so a repeat or plan keeps it. */
    fun setEmom(workout: Workout, exerciseId: String, seconds: Int?, rounds: Int? = null, reps: Int? = null) {
        editExercises(workout.id) { list ->
            list.map {
                if (it.id != exerciseId) it
                else it.copy(emomSeconds = seconds, targetSets = rounds ?: it.targetSets, targetReps = reps ?: it.targetReps)
            }
        }
    }

    /** An EMOM's settings: [rounds] of [reps], every [seconds] (the exercise's target becomes rounds × reps). */
    fun saveEmom(workout: Workout, exercise: WorkoutExercise, rounds: Int, reps: Int, seconds: Int, sets: List<WorkoutSet>) {
        if (exercise.emomSeconds != seconds || exercise.targetSets != rounds || exercise.targetReps != reps) {
            setEmom(workout, exercise.id, seconds, rounds, reps)
        }
        topUpSets(workout, exercise, sets, rounds, reps)
    }

    /** Starts the EMOM timer for an exercise: [rounds] sets, one every [seconds], after a short lead-in. */
    fun startEmom(workout: Workout, exercise: WorkoutExercise, rounds: Int, reps: Int, seconds: Int, sets: List<WorkoutSet>) {
        saveEmom(workout, exercise, rounds, reps, seconds, sets)
        rest.stop()
        emom.start(workout.id, exercise.id, exercise.name, rounds, seconds, nowMillis())
    }

    /** Does the exercise as a circuit with the next one ([join]), or takes it out of its circuit. */
    fun setCircuit(workout: Workout, exerciseId: String, join: Boolean) {
        val id = newId()
        editExercises(workout.id) { list ->
            val i = list.indexOfFirst { it.id == exerciseId }
            if (i < 0) list
            else if (join) joinWithNext(list, i, id, { it.circuitId }) { e, c -> e.copy(circuitId = c) }
            else leaveCircuit(list, i, id, { it.circuitId }) { e, c -> e.copy(circuitId = c) }
        }
    }

    /** Moves an exercise up (-1) or down (+1) in the workout. */
    fun moveExercise(workout: Workout, exerciseId: String, delta: Int) {
        editExercises(workout.id) { current ->
            val list = current.toMutableList()
            val i = list.indexOfFirst { it.id == exerciseId }
            val j = i + delta
            if (i >= 0 && j in list.indices) list.add(j, list.removeAt(i))
            list
        }
    }

    fun deleteWorkout(wid: String) {
        val pid = currentPid
        // Its EMOM would run on unseen, and while one runs, ticking a set starts no rest timer.
        emom.stopFor(wid)
        task {
            // A finished one also wrote remembered weights, "Last time" and bests: go back to each
            // setup's previous session (as if this workout had no exercises), then delete it.
            val workout = repo.getWorkout(pid, wid)
            val weights = if (workout?.finishedAt == null) emptyMap()
            else freshMemory(pid).refinish(workout.copy(exercises = emptyList()), emptyList(), repo.getProgress(pid)).memory
            repo.deleteWorkout(pid, wid, weights)
        }
        back()
    }

    /** Saves everything as a JSON file through the share sheet (to Files, Drive, email…). */
    fun exportData(platform: AppPlatform) = busyTask {
        val pid = currentPid.takeIf { it.isNotEmpty() } ?: return@busyTask
        val now = nowMillis()
        val data = repo.exportAll(pid, now)
        platform.shareFile(exportFileName(now), "application/json", data.toJson().encodeToByteArray())
    }

    override fun onCleared() {
        recipes.close()
    }

    // ---- helpers ----

    private fun task(block: suspend () -> Unit) = ctx.task(block)

    private fun busyTask(block: suspend () -> Unit) {
        if (busy.value) return
        busy.value = true
        viewModelScope.launch {
            try {
                block()
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                message.value = friendlyError(e)
            } finally {
                busy.value = false
            }
        }
    }
}
