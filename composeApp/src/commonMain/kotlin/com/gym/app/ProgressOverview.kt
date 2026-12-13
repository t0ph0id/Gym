package com.gym.app

import kotlinx.datetime.TimeZone

/*
 * The Progress tab's overview: one row per exercise variant (grip, one side and hold count as their own),
 * each person's latest top set with a trend against their previous session on the same setup,
 * grouped by muscle, plus a summary for this month. Pure logic, unit tested.
 */

/** "20 × 12"; holds as "5 kg · 20 s" (or "20 s" without weight). */
fun setLabel(weight: Double?, reps: Int?, hold: Boolean, carry: Boolean = false): String = when {
    hold && weight != null && weight > 0 -> "${formatWeight(weight)} kg · ${reps ?: 0} s"
    hold -> "${reps ?: 0} s"
    carry && weight != null && weight > 0 -> "${formatWeight(weight)} kg × ${reps ?: 0} m"
    carry -> "${reps ?: 0} m"
    weight != null && weight > 0 && reps != null -> "${formatWeight(weight)} × $reps"
    weight != null && weight > 0 -> "${formatWeight(weight)} kg"
    else -> "${reps ?: 0} reps"
}

/** A loaded carry (suitcase carry, farmer's walk): logged as metres walked, not reps. */
fun isCarry(name: String): Boolean = name.lowercase().let { "carry" in it || "farmer" in it }

/** This session's top set, worded as in [setLabel]. */
val ProgressPoint.topText: String get() = setLabel(topWeight, topReps, hold, isCarry(exercise))

/** [NewSetup]: done before, but not on this gym/machine/grip, so there's nothing like-for-like to compare. */
enum class TrendKind { New, NewSetup, Up, Same, Down }

/** How a session compares with the previous one: "↑ 2.5 kg", "↑ 2 reps", "↑ 5 s", "→ same", "new". */
data class Trend(val kind: TrendKind, val text: String)

private fun plural(n: Int, one: String, many: String) = if (n == 1) "$n $one" else "$n $many"

/**
 * [latest] against [previous] (the session before, same setup). Normal sets: heavier wins, then more
 * reps at the same weight. One side holds: longer wins, then heavier.
 */
fun trend(latest: ProgressPoint, previous: ProgressPoint?): Trend {
    if (previous == null) return Trend(TrendKind.New, "new")
    val dw = (latest.topWeight ?: 0.0) - (previous.topWeight ?: 0.0)
    val dr = (latest.topReps ?: 0) - (previous.topReps ?: 0)
    fun weight() = formatWeight(kotlin.math.abs(dw)) + " kg"
    fun reps() = if (latest.hold) "${kotlin.math.abs(dr)} s" else plural(kotlin.math.abs(dr), "rep", "reps")
    val (first, second) = if (latest.hold) dr.toDouble() to dw else dw to dr.toDouble()
    return when {
        first > 0 -> Trend(TrendKind.Up, "↑ " + if (latest.hold) reps() else weight())
        first < 0 -> Trend(TrendKind.Down, "↓ " + if (latest.hold) reps() else weight())
        second > 0 -> Trend(TrendKind.Up, "↑ " + if (latest.hold) weight() else reps())
        second < 0 -> Trend(TrendKind.Down, "↓ " + if (latest.hold) weight() else reps())
        else -> Trend(TrendKind.Same, "→ same")
    }
}

/** The number a personal best is about: seconds for a hold, top weight otherwise; null when it wasn't entered. */
fun ProgressPoint.bestOrNull(): Double? = if (hold) topReps?.toDouble() else topWeight

private fun ProgressPoint.bestValue(): Double = bestOrNull() ?: 0.0

/** A new best: beats every earlier session on the same setup (the first one doesn't count). */
fun isPersonalBest(point: ProgressPoint, history: List<ProgressPoint>): Boolean {
    val earlier = history.filter { it.uid == point.uid && it.setupKey == point.setupKey && it.at < point.at }
    return earlier.isNotEmpty() && point.bestValue() > earlier.maxOf { it.bestValue() }
}

/**
 * The sessions in [points] that were new personal bests (see [isPersonalBest]), worked out in one
 * pass per person and setup rather than rescanning the history for every session.
 */
fun personalBests(points: List<ProgressPoint>): Set<ProgressPoint> {
    val bests = mutableSetOf<ProgressPoint>()
    points.groupBy { it.uid to it.setupKey }.values.forEach { list ->
        var top: Double? = null
        list.sortedBy { it.at }.forEach { p ->
            val v = p.bestValue()
            if (top != null && v > top!!) bests += p
            top = maxOf(top ?: v, v)
        }
    }
    return bests
}

/** Which version of an exercise a session was: its grip, one side or both, normal or a hold. */
val ProgressPoint.variant: String get() = listOf(gripKey(grip).orEmpty(), oneSide, hold).joinToString("|")

/**
 * One person's line on a row: their latest session, its trend, whether it was a new best, and
 * when they set bests on this row (for the month summary).
 */
data class PersonProgress(val latest: ProgressPoint, val trend: Trend, val best: Boolean, val bestsAt: List<Long> = emptyList())

data class ProgressRow(
    /** Opens the exercise's charts. */
    val exerciseKey: String,
    /** "Seated cable row (wide grip)" */
    val label: String,
    val target: Target?,
    val group: ProgressGroup,
    val lastAt: Long,
    val sessions: Int,
    /** By person, in the order of the members passed in. */
    val people: Map<String, PersonProgress>,
    /** Gym ids and machine brands it was done with, for search. */
    val brands: Set<String>,
    /** [ProgressPoint.variant], so its chart opens on this grip / side / hold. */
    val variant: String = "",
)

/** Progress groups, in order; biceps and triceps share Arms. */
enum class ProgressGroup(val label: String) {
    Legs("Legs"), Back("Back"), Chest("Chest"), Glutes("Glutes"), Shoulders("Shoulders"), Arms("Arms"), Core("Core"), Other("Cardio & other");

    companion object {
        fun of(region: Muscle?): ProgressGroup = when (region) {
            Muscle.Legs -> Legs
            Muscle.Back -> Back
            Muscle.Chest -> Chest
            Muscle.Glutes -> Glutes
            Muscle.Shoulders -> Shoulders
            Muscle.Biceps, Muscle.Triceps -> Arms
            Muscle.Core -> Core
            Muscle.FullBody, Muscle.Other, null -> Other
        }
    }
}

/** One row per exercise variant (name + grip + one side / hold) that [members] have done, newest first. */
fun progressRows(points: List<ProgressPoint>, members: List<String>, own: Map<String, Muscle> = emptyMap()): List<ProgressRow> =
    points.filter { it.uid in members }.let { mine ->
    val bests = personalBests(mine)
    mine.groupBy { it.exerciseKey to it.variant }
        .map { (_, list) ->
            val sorted = list.sortedBy { it.at }
            val last = sorted.last()
            val target = targetOf(last.exercise, own)
            ProgressRow(
                exerciseKey = last.exerciseKey,
                label = exerciseLabel(last.exercise, last.oneSide, last.grip, last.hold),
                target = target,
                group = ProgressGroup.of(target?.region ?: muscleOf(last.exercise, own)),
                lastAt = last.at,
                sessions = sorted.map { it.workoutId }.distinct().size,
                people = members.mapNotNull { m ->
                    val theirs = sorted.filter { it.uid == m }
                    val latest = theirs.lastOrNull() ?: return@mapNotNull null
                    val previous = theirs.lastOrNull { it.at < latest.at && it.setupKey == latest.setupKey }
                    val t = if (previous == null && theirs.any { it.at < latest.at }) Trend(TrendKind.NewSetup, "new machine") else trend(latest, previous)
                    m to PersonProgress(latest, t, latest in bests, theirs.filter { it in bests }.map { it.at })
                }.toMap(),
                brands = sorted.flatMap { listOfNotNull(it.brand, it.gymId) }.toSet(),
                variant = last.variant,
            )
        }
        .sortedByDescending { it.lastAt }
    }

/** Does a row match a Progress search? Its name (with grip), muscle part, or a machine brand/gym. */
fun ProgressRow.matches(query: String, gymName: (String) -> String = { it }): Boolean {
    val q = query.trim().lowercase()
    if (q.isEmpty()) return true
    return label.lowercase().contains(q) || target?.label?.lowercase()?.contains(q) == true ||
        group.label.lowercase().contains(q) || brands.any { it.lowercase().contains(q) || gymName(it).lowercase().contains(q) }
}

/** This month so far, for [members]: exercises with a new personal best, that went up, and new ones. */
data class MonthSummary(val bests: Int, val up: Int, val new: Int)

/** [rows] may cover more people than [members] (the list shows both); only [members] count. */
fun monthSummary(rows: List<ProgressRow>, members: List<String>, now: Long, tz: TimeZone = TimeZone.currentSystemDefault()): MonthSummary =
    MonthSummary(
        rows.count { it.hadBest(members, now, tz) },
        rows.count { it.changed(TrendKind.Up, members, now, tz) },
        rows.count { it.changed(TrendKind.New, members, now, tz) },
    )

/** Whether one of [members] set a new best on this row this month (the summary's "bests" filter). */
fun ProgressRow.hadBest(members: List<String>, now: Long, tz: TimeZone = TimeZone.currentSystemDefault()): Boolean {
    val today = localDate(now, tz)
    return members.any { m -> people[m]?.bestsAt?.any { localDate(it, tz).let { d -> d.year == today.year && d.month == today.month } } == true }
}

/** Whether one of [members]' latest session on this row is this month and trended [kind] (the summary's filters). */
fun ProgressRow.changed(kind: TrendKind, members: List<String>, now: Long, tz: TimeZone = TimeZone.currentSystemDefault()): Boolean {
    val today = localDate(now, tz)
    return members.any { m ->
        people[m]?.let { p -> p.trend.kind == kind && localDate(p.latest.at, tz).let { it.year == today.year && it.month == today.month } } == true
    }
}
