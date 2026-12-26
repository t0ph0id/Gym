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
import com.gym.app.state.RestTimer
import com.gym.app.state.VmContext
import com.gym.app.state.WorkoutEdits
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest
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

    init {
        // Your partner left, which blanks the invite code: make a new one, trying again until online.
        viewModelScope.launch {
            partnership.collectLatest { pair ->
                while (pair != null && pair.needsCode(uid)) {
                    try {
                        repo.renewCode(pair.id, uid)
                        break // the new code arrives as the next value
                    } catch (e: Exception) {
                        if (e is CancellationException) throw e
                        delay(30_000)
                    }
                }
            }
        }
    }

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

    /** Changing a workout: its sets, exercises, warm-up and EMOM. */
    val edits = WorkoutEdits(ctx, gyms, emom, rest, memory, partnership, { uid }, ::members, ::nameOf) { undoNotice.value = it }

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

    /** The Sixty nine logo is showing (the Easter egg). */
    var sixtyNine by mutableStateOf(false)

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
        val sets = workout.exercises.flatMap { edits.newSets(workout, it, members) }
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
        val sets = workout.exercises.flatMap { edits.newSets(workout, it, members) }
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

    /** Watch sessions I've waved away as not part of a workout (start times), until the app closes. */
    var dismissedCardio by mutableStateOf(emptySet<Long>())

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
