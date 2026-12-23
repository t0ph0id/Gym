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
    0 -> t("today")
    1 -> t("yesterday")
    else -> t("{0} days ago", days)
}

/**
 * What a set is missing as it's ticked off, with the values to offer from its nearest set before
 * (else after) that has them. Weight isn't asked for bodyweight exercises, or when another ticked
 * set of the same exercise has none (done without weight on purpose). Null when nothing's missing.
 */
data class MissingSetValues(val weight: Boolean, val reps: Boolean, val useWeight: Double?, val useReps: Int?, val from: WorkoutSet?)

fun missingOnTick(set: WorkoutSet, theirSets: List<WorkoutSet>, bodyweight: Boolean): MissingSetValues? {
    // A warm-up takes its numbers from other warm-ups, a working set from working sets.
    val others = theirSets.filter { it.id != set.id && it.exerciseId == set.exerciseId && it.uid == set.uid && it.warmUp == set.warmUp }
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

/**
 * A day as Quick start shows it: the [muscles] it mainly works (from the last time), those still
 * [resting] (see [restingFor]; trained in the last [REST_DAYS] days), how much they [need]
 * (sets in the last 8 weeks, as Suggest counts them; lower = more needed), and a short [reason].
 */
data class RankedDay(
    val day: TrainingDay,
    val muscles: List<Muscle>,
    val resting: List<Muscle>,
    val need: Double,
    val reason: String? = null,
)

/** The muscles a workout mainly works: each with at least a quarter of its exercises, most first. */
fun mainMuscles(workout: Workout, own: Map<String, Muscle> = emptyMap()): List<Muscle> {
    val regions = workout.exercises.mapNotNull { targetOf(it.name, own)?.region }.filter { it in PLANNED_MUSCLES }
    val counts = regions.groupingBy { it }.eachCount()
    return counts.entries.filter { it.value * 4 >= regions.size }
        .sortedWith(compareByDescending<Map.Entry<Muscle, Int>> { it.value }.thenBy { PLANNED_MUSCLES.indexOf(it.key) })
        .map { it.key }
}

/** The part of [muscle] each of [workout]'s exercises for it works. */
private fun partsOf(workout: Workout, muscle: Muscle, own: Map<String, Muscle>): List<Target> =
    workout.exercises.mapNotNull { targetOf(it.name, own) }.filter { it.region == muscle }

/**
 * Whether [muscle] still rests as far as repeating [workout] goes: at least half its exercises for
 * it work a part in [recent]. So deadlifts rest after deadlifts, though the rest of the back is fresh.
 */
fun restingFor(workout: Workout, muscle: Muscle, recent: Set<Target>, own: Map<String, Muscle> = emptyMap()): Boolean {
    val parts = partsOf(workout, muscle, own)
    return parts.isNotEmpty() && parts.count { it in recent } * 2 >= parts.size
}

/**
 * Which of Quick start's days ([ranked], in order) to show first: those done more than once, plus the
 * next ones in the order until there are [atLeast]. The other one-offs wait behind "Show more".
 */
fun mainDays(ranked: List<RankedDay>, atLeast: Int = 5): List<RankedDay> {
    val usual = ranked.filter { it.day.times > 1 }
    val filler = ranked.filter { it.day.times <= 1 }.take((atLeast - usual.size).coerceAtLeast(0))
    return ranked.filter { it in usual || it in filler }
}

/**
 * [days] in the order Suggest a plan would pick them: days whose muscles aren't resting first, the
 * least trained of those first (over the same 8 weeks), then the one done longest ago. Days with a
 * resting muscle go last, saying which ("Legs trained yesterday"); the top day says "least trained".
 */
fun rankDays(
    days: List<TrainingDay>,
    points: List<ProgressPoint>,
    members: List<String>,
    now: Long,
    own: Map<String, Muscle> = emptyMap(),
    ownAlso: Map<String, List<Target>> = emptyMap(),
    tz: TimeZone = TimeZone.currentSystemDefault(),
): List<RankedDay> {
    val loads = muscleLoads(points, members, now - 56 * 86_400_000L, own, ownAlso).associateBy { it.muscle }
    val recent = recentTargets(points, members, now, own)
    val today = localDate(now, tz)
    val ranked = days.map { d ->
        val muscles = mainMuscles(d.last, own)
        val resting = muscles.filter { restingFor(d.last, it, recent, own) }
        val need = muscles.map { loads[it]?.need ?: 0.0 }.average().takeUnless { it.isNaN() } ?: Double.MAX_VALUE
        val reason = resting.firstOrNull()?.let { m ->
            // When the parts this day works were last trained, not just any part of the muscle.
            val parts = partsOf(d.last, m, own)
            val ago = loads[m]?.targets?.filter { it.target in parts && it.target in recent }?.mapNotNull { it.lastAt }?.maxOrNull()?.let { localDate(it, tz).daysUntil(today) }
            ago?.let { t("{0} trained {1}", muscleName(m), daysAgoLabel(it)) } ?: t("{0} resting", muscleName(m))
        }
        RankedDay(d, muscles, resting, need, reason)
    }.sortedWith(compareBy<RankedDay>({ it.resting.isNotEmpty() }, { it.need }, { -it.day.daysAgo }, { it.day.name.lowercase() }))
    val top = ranked.firstOrNull()?.takeIf { points.isNotEmpty() && it.resting.isEmpty() && it.muscles.isNotEmpty() } ?: return ranked
    return listOf(top.copy(reason = t("least trained"))) + ranked.drop(1)
}

/**
 * A plan name from what its exercises work, like the names people give their days. With up to three
 * kinds of exercise it names each, in plan order and as specifically as is natural: "Chest & Triceps",
 * "Deadlifts, Glutes, Adductors & Calves" (calves, hamstrings, adductors and deadlifts get their own
 * name unless there's a general legs exercise to fold them into; four kinds only if that fits). With more, it names the main muscles ("Legs & Shoulders"),
 * or "Full body" for four or more. Only cardio or unknown exercises make "Cardio" or "Workout".
 * A name already in [taken] gets " 2", " 3"…
 */
fun planNameFor(exerciseNames: List<String>, own: Map<String, Muscle> = emptyMap(), taken: Collection<String> = emptyList()): String {
    val base = specificName(exerciseNames, own) ?: broadName(exerciseNames, own)
    val used = taken.map { it.trim().lowercase() }.toSet()
    if (base.lowercase() !in used) return base
    return generateSequence(2) { it + 1 }.map { "$base $it" }.first { it.lowercase() !in used }
}

/** What an exercise counts as in a specific name: its muscle, or a part of it (see [specificName]). */
private sealed interface NamePart {
    data class Of(val muscle: Muscle) : NamePart
    data class Part(val target: Target) : NamePart
    data object Deadlifts : NamePart
}

/** Names each kind of exercise, if there are at most three; null otherwise. */
private fun specificName(exerciseNames: List<String>, own: Map<String, Muscle>): String? {
    var parts = exerciseNames.mapNotNull { name ->
        val muscle = muscleOf(name, own)?.takeIf { it in PLANNED_MUSCLES } ?: return@mapNotNull null
        val target = targetOf(name, muscle)
        when {
            muscle == Muscle.Legs && target in listOf(Target.Calves, Target.Hamstrings, Target.Adductors) -> NamePart.Part(target!!)
            muscle == Muscle.Back && target == Target.LowerBack && "deadlift" in name.lowercase() -> NamePart.Deadlifts
            else -> NamePart.Of(muscle)
        }
    }
    // A leg day with squats or presses is just "Legs", whatever else it has for the legs.
    if (NamePart.Of(Muscle.Legs) in parts) parts = parts.map { if (it is NamePart.Part || it == NamePart.Deadlifts) NamePart.Of(Muscle.Legs) else it }
    val kinds = parts.distinct()
    val regions = kinds.map {
        when (it) {
            is NamePart.Of -> it.muscle
            is NamePart.Part -> it.target.region
            NamePart.Deadlifts -> Muscle.Back
        }
    }.distinct()
    // Up to three kinds, or four if they're still only three muscle groups and the name fits.
    if (kinds.isEmpty() || kinds.size > 4 || regions.size > 3) return null
    val name = joinNames(kinds.map {
        when (it) {
            is NamePart.Of -> muscleName(it.muscle)
            is NamePart.Part -> t(it.target.label)
            NamePart.Deadlifts -> t("Deadlifts")
        }
    })
    return name.takeIf { kinds.size <= 3 || it.length <= PLAN_NAME_MAX }
}

/** The longest plan name the editor takes. */
const val PLAN_NAME_MAX = 40

/** The main muscles (each at least a quarter of the exercises), or "Full body" for four or more. */
private fun broadName(exerciseNames: List<String>, own: Map<String, Muscle>): String {
    val regions = exerciseNames.mapNotNull { targetOf(it, own)?.region ?: muscleOf(it, own) }
    val planned = regions.filter { it in PLANNED_MUSCLES }
    val counts = planned.groupingBy { it }.eachCount()
    val main = counts.entries.filter { it.value * 4 >= planned.size }
        .sortedWith(compareByDescending<Map.Entry<Muscle, Int>> { it.value }.thenBy { PLANNED_MUSCLES.indexOf(it.key) })
        .map { it.key }
    return when {
        main.isEmpty() -> if (Muscle.FullBody in regions) t("Cardio") else t("Workout")
        main.size >= 4 -> t("Full body")
        else -> joinNames(main.map { muscleName(it) })
    }
}

/** "Chest", "Chest & Triceps", "Legs, Glutes & Core". */
private fun joinNames(names: List<String>): String =
    if (names.size == 1) names[0] else t("{0} & {1}", names.dropLast(1).joinToString(", "), names.last())

// ---- warm-up sets ----

/** Where a set goes among [others] (one person's sets of one exercise): after the last warm-up, or after the last working set. */
fun orderFor(warmUp: Boolean, others: List<WorkoutSet>): Int =
    if (warmUp) (others.filter { it.warmUp }.maxOfOrNull { it.order } ?: (WARM_UP_ORDER - 1)) + 1
    else (others.filter { !it.warmUp }.maxOfOrNull { it.order } ?: -1) + 1

/**
 * A new warm-up set for [member], after their other warm-ups in [existing]: like the last warm-up,
 * else half the working weight (rounded down to 2.5 kg; empty for bodyweight) for 10 reps.
 */
fun newWarmUpSet(
    existing: List<WorkoutSet>,
    exercise: WorkoutExercise,
    member: String,
    id: String,
    updatedBy: String,
    now: Long,
    rememberedWeight: () -> Double?,
): WorkoutSet {
    val theirs = existing.filter { it.uid == member && it.exerciseId == exercise.id }
    val lastWarmUp = theirs.filter { it.warmUp }.maxByOrNull { it.order }
    val working = theirs.filter { !it.warmUp }.minByOrNull { it.order }?.weight ?: rememberedWeight()
    val half = working?.let { w -> kotlin.math.floor(w / 2 / 2.5) * 2.5 }?.takeIf { it > 0 }
    return WorkoutSet(
        id = id,
        exerciseId = exercise.id,
        uid = member,
        order = orderFor(true, theirs),
        weight = lastWarmUp?.weight ?: half,
        reps = lastWarmUp?.reps ?: 10,
        warmUp = true,
        updatedBy = updatedBy,
        updatedAt = now,
    )
}

/** [list] with exercise [exerciseId] renamed to [name]; its setup, sets and circuit stay as they were. */
fun swapName(list: List<WorkoutExercise>, exerciseId: String, name: String): List<WorkoutExercise> =
    list.map { if (it.id == exerciseId && name.isNotBlank()) it.copy(name = name.trim()) else it }
