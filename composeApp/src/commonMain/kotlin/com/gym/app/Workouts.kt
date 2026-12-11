package com.gym.app

import kotlinx.datetime.TimeZone
import kotlinx.datetime.daysUntil

/**
 * A fresh copy of [source] to do again: same name and exercises (with their machine brand and
 * one side / hold type), new ids, nothing ticked, and no warm-up or cool-down. Brands the chosen gym doesn't have are dropped, and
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
        // No warm-up or cool-down: that depends on which machines are free on the day, and the
        // watch's sessions fill it in (see CardioMatch).
        people = people,
    )

/**
 * One of your usual workouts ("Back & Biceps"), from History: the [last] time you did it, how many
 * calendar days ago, how often it's in the loaded history, and the last time at each gym ([atGym],
 * by gym id), since the exercises and machines can differ per gym.
 */
data class TrainingDay(val name: String, val last: Workout, val daysAgo: Int, val times: Int, val atGym: Map<String, Workout> = emptyMap()) {
    /** What to start from at [gymId]: the last time there, or the last time anywhere. */
    fun sourceFor(gymId: String): Workout = atGym[gymId] ?: last
}

/**
 * What makes two workouts the same kind of day: their names' parts, in any order and spelling of
 * "and" ("Back and biceps" = "Back & Biceps", "Chest/triceps" = "Chest & Triceps").
 */
fun dayKey(name: String): String =
    name.lowercase().replace(" and ", "&").split('&', '/', '+', ',')
        .map { it.trim() }.filter { it.isNotEmpty() }.sorted().joinToString("&")

/**
 * [member]'s usual days from finished [workouts], the one done longest ago first (that's usually
 * next). Each starts from the last time it was done. Workouts still called "Workout" or without
 * exercises (cardio only) aren't a kind of day.
 */
fun yourDays(workouts: List<Workout>, member: String, now: Long, tz: TimeZone = TimeZone.currentSystemDefault()): List<TrainingDay> {
    val today = localDate(now, tz)
    return workouts
        .filter { it.finishedAt != null && it.includes(member) && it.exercises.isNotEmpty() && it.name.trim() != DEFAULT_WORKOUT_NAME }
        .groupBy { dayKey(it.name) }
        .filterKeys { it.isNotEmpty() }
        .map { (_, list) ->
            val last = list.maxBy { it.startedAt }
            val atGym = list.filter { it.gymId != null }.groupBy { it.gymId!! }.mapValues { (_, w) -> w.maxBy { it.startedAt } }
            TrainingDay(last.name.trim(), last, localDate(last.startedAt, tz).daysUntil(today), list.size, atGym)
        }
        .sortedWith(compareByDescending<TrainingDay> { it.daysAgo }.thenBy { it.name.lowercase() })
}

/** "today", "yesterday", "9 days ago". */
fun daysAgoLabel(days: Int): String = when (days) {
    0 -> "today"
    1 -> "yesterday"
    else -> "$days days ago"
}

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
