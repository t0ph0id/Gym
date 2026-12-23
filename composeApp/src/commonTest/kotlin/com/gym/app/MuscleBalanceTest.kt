package com.gym.app

import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class MuscleBalanceTest {
    private val day = 86_400_000L
    private val now = 1_795_003_200_000L // Wednesday 18 Nov 2026, 12:00 UTC
    private val utc = TimeZone.UTC

    private fun point(uid: String, exercise: String, sets: Int, daysAgo: Int) = ProgressPoint(
        id = "w$daysAgo$uid$exercise", workoutId = "w$daysAgo", uid = uid, exercise = exercise,
        exerciseKey = exerciseKey(exercise), at = now - daysAgo * day, sets = sets,
    )

    private val history = listOf(
        point("chris", "Leg press", 3, 1), // this week
        point("chris", "Chest press machine", 3, 1),
        point("chris", "Smith squat", 4, 3), // Sunday: last week
        point("tester", "Leg press", 2, 9), // Monday two weeks back
        point("chris", "Lat pulldown", 5, 40), // outside 4 weeks, inside 8
    )

    @Test
    fun weeksPerPersonOldestFirst() {
        val b = muscleBalance(history, listOf("chris", "tester"), now, BalancePeriod.Four, tz = utc)!!
        val legs = b.weeks.getValue(Muscle.Legs)
        assertEquals(listOf(LocalDate(2026, 10, 26), LocalDate(2026, 11, 2), LocalDate(2026, 11, 9), LocalDate(2026, 11, 16)), legs.map { it.monday })
        assertEquals(listOf(0.0, 0.0, 4.0, 3.0), legs.map { it.sets.getValue("chris") })
        assertEquals(listOf(0.0, 0.0, 2.0, 0.0), legs.map { it.sets.getValue("tester") })
        assertEquals(3, b.workouts)
        // Both of us: legs count Tester, who did fewer.
        val legLoad = b.loads.first { it.muscle == Muscle.Legs }
        assertEquals("tester", legLoad.lowest)
        assertEquals(2.0, legLoad.sets)
        assertEquals(false, legLoad.even)
        // Neither did core: the same for both.
        assertEquals(true, b.loads.first { it.muscle == Muscle.Core }.even)
    }

    @Test
    fun periodSetsTheWindow() {
        val four = muscleBalance(history, listOf("chris"), now, BalancePeriod.Four, tz = utc)!!
        val eight = muscleBalance(history, listOf("chris"), now, BalancePeriod.Eight, tz = utc)!!
        assertEquals(0.0, four.loads.first { it.muscle == Muscle.Back }.sets)
        assertEquals(5.0, eight.loads.first { it.muscle == Muscle.Back }.sets)
        assertEquals(8, eight.weeks.getValue(Muscle.Back).size)
        assertEquals(5.0, eight.weeks.getValue(Muscle.Back).sumOf { it.sets.getValue("chris") })
        assertEquals(13, muscleBalance(history, listOf("chris"), now, BalancePeriod.Quarter, tz = utc)!!.weeks.getValue(Muscle.Core).size)
    }

    @Test
    fun restingMatchesSuggest() {
        val b = muscleBalance(history, listOf("chris"), now, BalancePeriod.Eight, tz = utc)!!
        // Chest was trained in the last 4 days; legs had only quads (1 of 4 parts), so it isn't resting.
        assertEquals(setOf(Muscle.Chest), b.resting)
    }

    @Test
    fun nothingLoggedGivesNull() {
        assertNull(muscleBalance(history, listOf("nobody"), now, BalancePeriod.Four, tz = utc))
    }
}
