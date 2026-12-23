package com.gym.app

import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.minus

/*
 * Progress → Muscle balance: the numbers Suggest a plan works from, as a chart. Sets per muscle and
 * per part over a period (for both of you, whoever trained each muscle least, as in Suggest), what's
 * resting now, and each muscle's sets per week for each person.
 */

/** [short] is for the chips, which have to fit on one line. */
enum class BalancePeriod(val label: String, val short: String, val weeks: Int) {
    Four("4 weeks", "4 wk", 4),
    Eight("8 weeks", "8 wk", 8),
    Quarter("3 months", "3 mo", 13),
}

/** One week of a muscle: its Monday and each person's finished sets that week (half for a muscle a set also worked). */
data class BalanceWeek(val monday: LocalDate, val sets: Map<String, Double>)

data class MuscleBalance(
    /** Every muscle, least trained first; for two people, whoever trained it least. */
    val loads: List<MuscleLoad>,
    /** Per muscle, the period's weeks oldest first (this week last). */
    val weeks: Map<Muscle, List<BalanceWeek>>,
    /** Muscles resting now: trained in the last [REST_DAYS] days, as Suggest sees it. */
    val resting: Set<Muscle>,
    /** Finished workouts in the period. */
    val workouts: Int,
)

/** Null when [members] have no finished sets at all. */
fun muscleBalance(
    points: List<ProgressPoint>,
    members: List<String>,
    now: Long,
    period: BalancePeriod,
    own: Map<String, Muscle> = emptyMap(),
    ownAlso: Map<String, List<Target>> = emptyMap(),
    tz: TimeZone = TimeZone.currentSystemDefault(),
): MuscleBalance? {
    val mine = points.filter { it.uid in members && it.sets > 0 }
    if (mine.isEmpty()) return null
    // Same window as Suggest a plan for 8 weeks, so the two show the same numbers.
    val from = now - period.weeks * 7 * 86_400_000L
    val loads = muscleLoads(points, members, from, own, ownAlso)
    val recent = recentTargets(points, members, now, own)

    val thisMonday = weekStart(localDate(now, tz))
    val mondays = (period.weeks - 1 downTo 0).map { thisMonday.minus(DatePeriod(days = 7 * it)) }
    val first = mondays.first()
    // (muscle, Monday, person, sets): each set in full for its main muscle, half for ones it also works.
    val counted = mine.flatMap { p ->
        val monday = weekStart(localDate(p.at, tz)).takeIf { it >= first } ?: return@flatMap emptyList()
        creditsOf(p, targetOf(p.exercise, own), ownAlso).map { (who, n) -> Triple(who.second.region, monday, who.first to n) }
    }
    val byMuscle = counted.groupBy { it.first }
    val weeks = PLANNED_MUSCLES.associateWith { m ->
        val here = byMuscle[m].orEmpty()
        mondays.map { monday ->
            val week = here.filter { it.second == monday }
            BalanceWeek(monday, members.associateWith { u -> week.filter { it.third.first == u }.sumOf { it.third.second } })
        }
    }
    val workouts = mine.filter { it.at >= from }.map { it.workoutId }.distinct().size
    return MuscleBalance(loads, weeks, PLANNED_MUSCLES.filter { resting(it, recent) }.toSet(), workouts)
}
