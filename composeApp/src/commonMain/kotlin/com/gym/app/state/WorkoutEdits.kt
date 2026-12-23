package com.gym.app.state

import com.gym.app.CardioExtra
import com.gym.app.CardioFill
import com.gym.app.Circuit
import com.gym.app.HealthStats
import com.gym.app.Partnership
import com.gym.app.PastSetup
import com.gym.app.UndoNotice
import com.gym.app.WeightMemory
import com.gym.app.Workout
import com.gym.app.WorkoutExercise
import com.gym.app.WorkoutSet
import com.gym.app.exerciseKey
import com.gym.app.exercises
import com.gym.app.joinWithNext
import com.gym.app.leaveCircuit
import com.gym.app.linkSetup
import com.gym.app.newId
import com.gym.app.newWarmUpSet
import com.gym.app.nowMillis
import com.gym.app.orderFor
import com.gym.app.swapName
import com.gym.app.t
import com.gym.app.weightKeys
import com.gym.app.withSetup
import dev.gitlive.firebase.firestore.FieldsAndValuesUpdateDSL
import kotlinx.coroutines.flow.StateFlow

/**
 * Changing a workout, running or finished: its sets, exercises, warm-up and cool-down, and EMOMs.
 * Starting, finishing and deleting one are in the view model, since they also change the screen.
 */
class WorkoutEdits internal constructor(
    private val ctx: VmContext,
    private val gyms: Gyms,
    private val emom: EmomTimer,
    private val rest: RestTimer,
    private val memory: StateFlow<WeightMemory>,
    private val partnership: StateFlow<Partnership?>,
    private val uid: () -> String,
    /** The people in a workout, me first. */
    private val members: (Workout) -> List<String>,
    private val nameOf: (String) -> String,
    /** Offers to put back something removed. */
    private val undo: (UndoNotice) -> Unit,
) {
    /** Sets for [members], filled in from their remembered weights (see [WeightMemory]). */
    internal fun newSets(workout: Workout, ex: WorkoutExercise, members: List<String>): List<WorkoutSet> =
        memory.value.newSets(workout, ex, members, uid(), nowMillis(), ::newId)

    /** Saves what changed from [before] to [after] in a set (only those fields, see [com.gym.app.GymRepository.updateSetFields]). */
    fun updateSet(wid: String, before: WorkoutSet, after: WorkoutSet) {
        if (after == before) return
        val pid = ctx.currentPid
        val me = uid()
        val now = nowMillis()
        ctx.task {
            ctx.repo.updateSetFields(pid, wid, after.id) {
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
        val pid = ctx.currentPid
        val last = existing.filter { !it.warmUp }.maxByOrNull { it.order }
        val set = WorkoutSet(
            id = newId(),
            exerciseId = exercise.id,
            uid = member,
            order = (last?.order ?: -1) + 1,
            weight = last?.weight ?: memory.value.weight(member, workout, exercise),
            reps = last?.reps ?: exercise.targetReps,
            updatedBy = uid(),
            updatedAt = nowMillis(),
        )
        ctx.task { ctx.repo.saveSet(pid, workout.id, set) }
    }

    /**
     * Adds a warm-up set for [member] after their other warm-ups (so before the working sets): like
     * the last warm-up, or the first one at half the working weight (to 2.5 kg) for 10 reps.
     */
    fun addWarmUpSet(workout: Workout, exercise: WorkoutExercise, member: String, existing: List<WorkoutSet>) {
        val pid = ctx.currentPid
        val set = newWarmUpSet(existing, exercise, member, newId(), uid(), nowMillis()) { memory.value.weight(member, workout, exercise) }
        ctx.task { ctx.repo.saveSet(pid, workout.id, set) }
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
        val pid = ctx.currentPid
        val plan = emomSetsForAll(sets, members(workout), count, reps, exercise, uid(), nowMillis(), ::newId, ramp = { m ->
            // Being turned on right now counts as an EMOM too.
            memory.value.ramp(m, workout, exercise.copy(emomSeconds = exercise.emomSeconds ?: 60))
        }) { m -> memory.value.weight(m, workout, exercise) }
        plan.changed.forEach { (before, after) -> updateSet(workout.id, before, after) }
        if (plan.added.isNotEmpty()) ctx.task { ctx.repo.saveSets(pid, workout.id, plan.added) }
    }

    /** Removes a set; one with anything entered can be put back with Undo. */
    fun removeSet(wid: String, set: WorkoutSet) {
        val pid = ctx.currentPid
        ctx.task { ctx.repo.deleteSet(pid, wid, set.id) }
        if (set.weight != null || set.done) {
            val what = if (set.warmUp) t("{0}'s warm-up set removed", nameOf(set.uid)) else t("{0}'s set {1} removed", nameOf(set.uid), set.order + 1)
            undo(UndoNotice(what) {
                ctx.task { ctx.repo.saveSet(pid, wid, set) }
            })
        }
    }

    /**
     * Adds exercises to a workout. [setups]: the past setup (grip, type, brand) to copy for each,
     * by [exerciseKey], so it matches its history and fills last time's weights.
     */
    fun addExercises(workout: Workout, names: List<String>, setups: Map<String, PastSetup> = emptyMap()) {
        if (names.isEmpty()) return
        val pid = ctx.currentPid
        val gymId = workout.gymId ?: gyms.homeId()
        val brandsHere = gyms.byId(gymId)?.brands.orEmpty()
        val exercises = names.map {
            val plain = WorkoutExercise(id = newId(), name = it.trim(), targetSets = (partnership.value?.defaultSets ?: 3), targetReps = (partnership.value?.defaultReps ?: 10))
            setups[exerciseKey(it)]?.let { s -> plain.withSetup(s, gymId, brandsHere) } ?: plain
        }
        val updated = workout.copy(exercises = workout.exercises + exercises)
        val members = members(workout)
        val sets = exercises.flatMap { newSets(updated, it, members) }
        ctx.task { ctx.repo.addExercisesToWorkout(pid, workout.id, exercises, sets) }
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
        extra: FieldsAndValuesUpdateDSL.() -> Unit = {},
        change: (List<WorkoutExercise>) -> List<WorkoutExercise>,
    ) {
        val pid = ctx.currentPid
        ctx.task {
            val current = ctx.repo.getWorkout(pid, wid) ?: return@task
            val list = change(current.exercises)
            if (list == current.exercises && sets.isEmpty() && deleteSetIds.isEmpty()) return@task
            ctx.repo.updateWorkout(pid, wid, sets, deleteSetIds) {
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
    fun joinWorkout(workout: Workout, member: String = uid()) {
        if (workout.includes(member)) return
        val pid = ctx.currentPid
        val updated = workout.copy(people = emptyList())
        val sets = workout.exercises.flatMap { newSets(updated, it, listOf(member)) }
        ctx.task { ctx.repo.updateWorkout(pid, workout.id, sets = sets) { "people" to emptyList<String>() } }
    }

    /** Changes where the whole workout happened. Exercises with their own gym keep it. */
    fun changeWorkoutGym(workout: Workout, sets: List<WorkoutSet>, gymId: String) {
        if (gymId == (workout.gymId ?: gyms.homeId())) return
        val newGym = gyms.byId(gymId)
        val updated = workout.copy(
            gymId = gymId,
            // A brand the new gym doesn't have can't have been used there.
            exercises = workout.exercises.map { ex ->
                if (ex.gymId == null && ex.brand != null && newGym != null && ex.brand !in newGym.brands) ex.copy(brand = null) else ex
            },
        )
        val refilled = memory.value.refill(workout, updated, sets, uid(), nowMillis())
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
        val workoutGym = workout.gymId ?: gyms.homeId()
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
        val links = partnership.value?.machineLinks.orEmpty()
        val key = weightKeys(changed.name, memory.value.gymOf(updated, changed), changed.brand, changed.oneSide, changed.grip, changed.hold).first()
        val newLinks = if (linkTo != null || unlink) linkSetup(links, key, linkTo) else links
        if (updated == workout && newLinks == links) return
        // Linked just now: the sets fill from the other gym's weights straight away.
        val before = memory.value
        val refilled = before.relinked(newLinks).refill(workout, updated, sets.filter { it.exerciseId == exerciseId }, uid(), nowMillis(), previous = before)
        if (newLinks != links) {
            val pid = ctx.currentPid
            ctx.task { ctx.repo.setMachineLinks(pid, newLinks) }
            ctx.message.value = if (linkTo != null) "Linked as the same machine" else "Unlinked"
        }
        editExercises(workout.id, refilled) { list -> list.map { if (it.id == exerciseId) changed else it } }
    }

    /** Saves a workout's warm-up ([warmUp] true) or cool-down, e.g. moves added or minutes logged mid-workout. */
    fun updateCircuit(workout: Workout, warmUp: Boolean, circuit: Circuit) {
        val pid = ctx.currentPid
        ctx.task { ctx.repo.updateWorkout(pid, workout.id) { (if (warmUp) "warmUp" else "mobility").to(Circuit.serializer(), circuit) } }
    }

    /** Fills warm-up/cool-down minutes (and my watch's figures) from matched watch sessions. */
    fun fillCardio(workout: Workout, fills: List<CardioFill>) {
        var warmUp = workout.warmUp
        var coolDown = workout.mobility
        for (f in fills) {
            val stats = f.session.stats?.copy(uid = uid())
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
            .withMinutes(name, extra.session.minutes, extra.session.stats?.copy(uid = uid()))
        updateCircuit(workout, extra.warmUp, added)
    }

    /** Saves my watch's calories and heart rate for the whole workout. */
    fun saveWorkoutHealth(workout: Workout, stats: HealthStats) {
        val pid = ctx.currentPid
        val me = uid()
        ctx.task { ctx.repo.updateWorkout(pid, workout.id) { "health.$me".to(HealthStats.serializer(), stats.copy(uid = me)) } }
    }

    fun renameWorkout(workout: Workout, name: String) {
        val clean = name.trim().take(40)
        if (clean.isEmpty() || clean == workout.name) return
        val pid = ctx.currentPid
        ctx.task { ctx.repo.updateWorkout(pid, workout.id) { "name" to clean } }
    }

    /**
     * Swaps an exercise logged under the wrong name for [name]: its sets, setup and circuit stay.
     * In a finished workout, charts and bests move over when the workout is closed ([refreshFinished]).
     */
    fun swapExercise(workout: Workout, exerciseId: String, name: String) {
        if (workout.exercises.none { it.id == exerciseId }) return
        editExercises(workout.id) { list -> swapName(list, exerciseId, name) }
    }

    /** Removes an exercise and all its sets (both people's) from the workout; Undo puts it back. */
    fun removeExercise(workout: Workout, exerciseId: String, sets: List<WorkoutSet>) {
        val pid = ctx.currentPid
        val index = workout.exercises.indexOfFirst { it.id == exerciseId }
        val exercise = workout.exercises.getOrNull(index) ?: return
        val removedSets = sets.filter { it.exerciseId == exerciseId }
        editExercises(workout.id, deleteSetIds = removedSets.map { it.id }) { list -> list.filter { it.id != exerciseId } }
        undo(UndoNotice(t("{0} removed", exercise.name)) {
            ctx.task {
                // Re-insert into the workout as it is now (your partner may have changed it since).
                val current = ctx.repo.getWorkout(pid, workout.id) ?: return@task
                if (current.exercises.any { it.id == exerciseId }) return@task
                val list = current.exercises.toMutableList().apply { add(index.coerceAtMost(size), exercise) }
                ctx.repo.updateWorkout(pid, workout.id, sets = removedSets) { exercises(list) }
            }
        })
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
}
