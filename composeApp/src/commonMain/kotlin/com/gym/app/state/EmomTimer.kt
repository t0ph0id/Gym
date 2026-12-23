package com.gym.app.state

import com.gym.app.WorkoutExercise
import com.gym.app.WorkoutSet
import com.gym.app.atRound
import kotlinx.coroutines.flow.MutableStateFlow

/** Seconds before the first round starts, to get to the bar. */
const val EMOM_LEAD_IN_SECONDS = 10

/**
 * A running EMOM ("every minute on the minute"): a set at the start of every [intervalMs], [rounds]
 * times, starting at [startsAt] (after the lead-in). Times are epoch millis.
 */
data class Emom(
    val workoutId: String,
    val exerciseId: String,
    val exerciseName: String,
    val startsAt: Long,
    val intervalMs: Long,
    val rounds: Int,
) {
    val endsAt: Long get() = startsAt + intervalMs * rounds

    /** 0 during the lead-in, 1..[rounds] while running, [rounds] + 1 once it's over. */
    fun round(now: Long): Int = when {
        now < startsAt -> 0
        now >= endsAt -> rounds + 1
        else -> ((now - startsAt) / intervalMs).toInt() + 1
    }

    /** When the next round starts: the start, a round's start, or the end; null once over. */
    fun nextBuzz(now: Long): Long? = when {
        now < startsAt -> startsAt
        now >= endsAt -> null
        else -> startsAt + intervalMs * round(now)
    }

    /** Whether a round started within the last [ms] (the bar flashes then). */
    fun justStarted(now: Long, ms: Long = 2_000): Boolean {
        val r = round(now)
        if (r !in 1..rounds) return false
        return now - (startsAt + intervalMs * (r - 1)) < ms
    }

    /** Millis left in the lead-in or the current round. */
    fun leftInRound(now: Long): Long = (nextBuzz(now) ?: now) - now
}

/** The EMOM timer: one at a time, on this phone only. Silent (no sound or vibration): the bar flashes each round. */
class EmomTimer {
    val running = MutableStateFlow<Emom?>(null)

    fun start(workoutId: String, exerciseId: String, name: String, rounds: Int, seconds: Int, now: Long) {
        running.value = Emom(
            workoutId, exerciseId, name,
            startsAt = now + EMOM_LEAD_IN_SECONDS * 1000L,
            intervalMs = seconds.coerceAtLeast(10) * 1000L,
            rounds = rounds.coerceAtLeast(1),
        )
    }

    /** Adds [by] rounds to the running one, keeping its rhythm (at most 60 in all). */
    fun extend(by: Int) {
        running.value = running.value?.let { it.copy(rounds = (it.rounds + by).coerceAtMost(60)) }
    }

    /** Stops it; with [onlyIf], only if that's still the one running. */
    fun stop(onlyIf: Emom? = null) {
        if (onlyIf == null || running.value == onlyIf) running.value = null
    }

    /** Stops it if it belongs to workout [workoutId] (finished, discarded or deleted). */
    fun stopFor(workoutId: String) {
        if (running.value?.workoutId == workoutId) running.value = null
    }
}

/** "1:00", "0:45", "2:30" */
fun formatInterval(seconds: Int): String = "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"

/**
 * Stepping up during an EMOM: when [ticked] is ticked at a new weight, your later unticked sets
 * follow it, as long as they're all at one weight (a ramp you planned set by set is left alone).
 * So is last time's build-up ([ramp]) while this set and the later ones are still on it.
 * Returns the sets to change, as (before, after).
 */
fun carryWeight(ticked: WorkoutSet, mine: List<WorkoutSet>, ramp: List<Double> = emptyList()): List<Pair<WorkoutSet, WorkoutSet>> {
    val weight = ticked.weight ?: return emptyList()
    val later = mine.filter { it.order > ticked.order && !it.done && it.id != ticked.id }
    val their = later.map { it.weight }.distinct().singleOrNull() ?: return emptyList()
    val round = mine.sortedBy { it.order }.mapIndexed { i, s -> s.id to i }.toMap()
    fun onRamp(s: WorkoutSet) = s.weight == round[s.id]?.let { ramp.atRound(it) }
    if (ramp.isNotEmpty() && onRamp(ticked) && later.all(::onRamp)) return emptyList()
    if (their == weight) return emptyList()
    return later.map { it to it.copy(weight = weight) }
}

/** What an EMOM's settings do to your sets: [changed] as (before, after), and [added] new ones. */
data class EmomSets(val changed: List<Pair<WorkoutSet, WorkoutSet>>, val added: List<WorkoutSet>)

/**
 * Your sets ([mine]) for an EMOM of [count] rounds: unticked ones get [reps] (when given), and new
 * ones are added like the last set until there are [count]. Never removes a set or changes a ticked one.
 * With a [ramp] (last time's build-up), added sets carry on along it; [fillRamp] (EMOM is being turned
 * on) also puts it into sets that still hold the plain remembered weight.
 */
fun emomSets(
    mine: List<WorkoutSet>,
    count: Int,
    reps: Int?,
    exercise: WorkoutExercise,
    uid: String,
    now: Long,
    newId: () -> String,
    /** Who's making the change (the phone running the timer), when it's someone else's sets. */
    updatedBy: String = uid,
    ramp: List<Double> = emptyList(),
    fillRamp: Boolean = false,
    rememberedWeight: () -> Double?,
): EmomSets {
    val sorted = mine.sortedBy { it.order }
    val fill = fillRamp && ramp.isNotEmpty() && sorted.none { it.done } && sorted.all { it.weight == rememberedWeight() }
    val after = sorted.mapIndexed { i, s ->
        if (s.done) s else s.copy(reps = reps ?: s.reps, weight = if (fill) ramp.atRound(i) else s.weight)
    }
    val changed = sorted.zip(after).filter { (a, b) -> a != b }
    val last = after.lastOrNull()
    val alongRamp = ramp.isNotEmpty() && (last == null || last.weight == ramp.atRound(after.lastIndex))
    val added = (mine.size until count).mapIndexed { i, _ ->
        WorkoutSet(
            id = newId(),
            exerciseId = exercise.id,
            uid = uid,
            order = (last?.order ?: -1) + 1 + i,
            weight = (if (alongRamp) ramp.atRound(mine.size + i) else last?.weight) ?: rememberedWeight(),
            reps = reps ?: last?.reps ?: exercise.targetReps,
            updatedBy = updatedBy,
            updatedAt = now,
        )
    }
    return EmomSets(changed, added)
}

/**
 * [emomSets] for everyone in the workout ([members]): the timer runs on one phone, so each
 * person's own working sets of [exercise] are topped up to [count] rounds (and given [reps]).
 */
fun emomSetsForAll(
    sets: List<WorkoutSet>,
    members: List<String>,
    count: Int,
    reps: Int?,
    exercise: WorkoutExercise,
    updatedBy: String,
    now: Long,
    newId: () -> String,
    ramp: (member: String) -> List<Double> = { emptyList() },
    rememberedWeight: (member: String) -> Double?,
): EmomSets {
    val each = members.map { member ->
        val theirs = sets.filter { it.uid == member && it.exerciseId == exercise.id && !it.warmUp }
        emomSets(theirs, count, reps, exercise, member, now, newId, updatedBy, ramp(member), fillRamp = exercise.emomSeconds == null) { rememberedWeight(member) }
    }
    return EmomSets(each.flatMap { it.changed }, each.flatMap { it.added })
}
