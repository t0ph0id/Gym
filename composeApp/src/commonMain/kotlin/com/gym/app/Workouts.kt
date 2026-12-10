package com.gym.app

/**
 * A fresh copy of [source] to do again: same name and exercises (with their machine brand and
 * one side / hold type), new ids, nothing ticked. Brands the chosen gym doesn't have are dropped, and
 * per-exercise "done at another gym" isn't carried over. [people] = who's training this time (empty = both).
 */
fun repeatOf(
    source: Workout,
    newWorkoutId: String,
    gymId: String,
    gym: GymLocation?,
    now: Long,
    people: List<String> = emptyList(),
    newId: () -> String,
): Workout =
    Workout(
        id = newWorkoutId,
        planId = source.planId,
        name = source.name,
        gymId = gymId,
        exercises = source.exercises.map {
            it.copy(
                id = newId(),
                gymId = null,
                brand = it.brand?.takeIf { b -> gym?.brands?.contains(b) != false },
            )
        },
        startedAt = now,
        warmUp = source.warmUp,
        mobility = source.mobility,
        people = people,
    )

/**
 * What a set is missing as it's ticked off, with the values to offer from its nearest set before
 * (else after) that has them. Weight isn't asked for bodyweight exercises, or when another ticked
 * set of the same exercise has none (done without weight on purpose). Null when nothing's missing.
 */
data class MissingSetValues(val weight: Boolean, val reps: Boolean, val useWeight: Double?, val useReps: Int?, val from: WorkoutSet?)

fun missingOnTick(set: WorkoutSet, theirSets: List<WorkoutSet>, bodyweight: Boolean): MissingSetValues? {
    val others = theirSets.filter { it.id != set.id && it.exerciseId == set.exerciseId && it.uid == set.uid }
    val noWeightOnPurpose = bodyweight || others.any { it.done && it.weight == null }
    val weight = set.weight == null && !noWeightOnPurpose
    val reps = set.reps == null
    if (!weight && !reps) return null
    // The closest set before this one with what's missing, else the closest after it.
    fun usable(s: WorkoutSet) = (!weight || s.weight != null) && (!reps || s.reps != null)
    val from = others.filter { it.order < set.order && usable(it) }.maxByOrNull { it.order }
        ?: others.filter { it.order > set.order && usable(it) }.minByOrNull { it.order }
    return MissingSetValues(weight, reps, from?.weight?.takeIf { weight }, from?.reps?.takeIf { reps }, from)
}
