package com.gym.app

import kotlinx.datetime.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ProgressOverviewTest {
    private val day = 86_400_000L
    private val now = 1_796_040_000_000L // Mon 30 Nov 2026, around noon UTC
    private val utc = TimeZone.UTC

    private fun p(
        uid: String, exercise: String, weight: Double?, reps: Int, daysAgo: Int,
        grip: String? = null, hold: Boolean = false, oneSide: Boolean = false, setup: String = "home", workout: String = "w$daysAgo",
    ) = ProgressPoint(
        id = "$workout$uid$exercise$grip", workoutId = workout, uid = uid, exercise = exercise, exerciseKey = exerciseKey(exercise),
        setupKey = setup, gymId = "home", grip = grip, oneSide = oneSide, hold = hold, at = now - daysAgo * day, topWeight = weight, topReps = reps, sets = 3,
    )

    @Test
    fun labels() {
        assertEquals("20 × 12", setLabel(20.0, 12, false))
        assertEquals("5 kg · 20 s", setLabel(5.0, 20, true))
        assertEquals("20 s", setLabel(0.0, 20, true))
        assertEquals("20 s", setLabel(null, 20, true))
        // Carries are metres walked.
        assertEquals("20 kg × 10 m", setLabel(20.0, 10, false, carry = true))
        assertEquals("30 m", setLabel(null, 30, false, carry = true))
        assertTrue(isCarry("Suitcase carry") && isCarry("Farmer's walk") && !isCarry("Deadlift"))
        assertEquals("12 reps", setLabel(null, 12, false))
    }

    @Test
    fun trends() {
        val prev = p("c", "Leg press", 60.0, 12, 7)
        assertEquals(Trend(TrendKind.New, "new"), trend(prev, null))
        assertEquals("↑ 2.5 kg", trend(p("c", "Leg press", 62.5, 10, 0), prev).text)
        assertEquals("↑ 2 reps", trend(p("c", "Leg press", 60.0, 14, 0), prev).text)
        assertEquals("↑ 1 rep", trend(p("c", "Leg press", 60.0, 13, 0), prev).text)
        assertEquals(TrendKind.Same, trend(p("c", "Leg press", 60.0, 12, 0), prev).kind)
        assertEquals(Trend(TrendKind.Down, "↓ 5 kg"), trend(p("c", "Leg press", 55.0, 15, 0), prev))
        // Holds: time first, then weight.
        val hold = p("c", "Plank", 5.0, 20, 7, hold = true)
        assertEquals("↑ 5 s", trend(p("c", "Plank", 0.0, 25, 0, hold = true), hold).text)
        assertEquals("↑ 2.5 kg", trend(p("c", "Plank", 7.5, 20, 0, hold = true), hold).text)
        // One side counts like any other set: weight first, then reps.
        val kick = p("c", "Glute kickback machine", 35.0, 12, 7, oneSide = true)
        assertEquals("↑ 5 kg", trend(p("c", "Glute kickback machine", 40.0, 10, 0, oneSide = true), kick).text)
        assertEquals("35 × 12", kick.topText)
        assertEquals("5 kg · 20 s", hold.topText)
    }

    @Test
    fun personalBestsBeatEveryEarlierSessionOnTheSameSetup() {
        val history = listOf(p("c", "Row", 40.0, 12, 20), p("c", "Row", 35.0, 12, 10), p("c", "Row", 42.5, 8, 0))
        assertTrue(isPersonalBest(history[2], history))
        assertFalse(isPersonalBest(history[1], history))
        assertFalse(isPersonalBest(history[0], history), "the first session isn't a best")
        // Another machine doesn't count as earlier.
        val other = p("c", "Row", 50.0, 12, 1, setup = "gym2")
        assertFalse(isPersonalBest(other, history + other))
    }

    @Test
    fun rowsPerVariantWithTrendsPerPerson() {
        val pts = listOf(
            p("c", "Seated cable row", 30.0, 12, 7, grip = "Wide grip"), p("c", "Seated cable row", 32.5, 12, 0, grip = "Wide grip"),
            p("g", "Seated cable row", 20.0, 13, 0, grip = "Wide grip"),
            p("c", "Seated cable row", 40.0, 12, 0, grip = "Narrow grip"),
            p("c", "Cable curl", 10.0, 12, 0), p("c", "Triceps pushdown", 15.0, 12, 3),
        )
        val rows = progressRows(pts, listOf("c", "g"))
        assertEquals(4, rows.size)
        val wide = rows.first { it.label == "Seated cable row (wide grip)" }
        assertEquals("↑ 2.5 kg", wide.people.getValue("c").trend.text)
        assertEquals("new", wide.people.getValue("g").trend.text)
        assertTrue(wide.people.getValue("c").best)
        assertEquals(2, wide.sessions)
        assertEquals(Target.UpperBack, wide.target)
        assertEquals(ProgressGroup.Back, wide.group)
        // Biceps and triceps both go under Arms.
        assertEquals(setOf(ProgressGroup.Arms), rows.filter { it.label in listOf("Cable curl", "Triceps pushdown") }.map { it.group }.toSet())
        // Done before, but on another machine: nothing to compare with.
        val moved = progressRows(listOf(p("c", "Leg press", 60.0, 12, 7, setup = "a"), p("c", "Leg press", 80.0, 12, 0, setup = "b")), listOf("c"))
        assertEquals(Trend(TrendKind.NewSetup, "new machine"), moved.single().people.getValue("c").trend)
        assertEquals(0, monthSummary(moved, listOf("c"), now, utc).new)
        // Only the chosen people.
        assertEquals(setOf("g"), progressRows(pts, listOf("g")).flatMap { it.people.keys }.toSet())
    }

    @Test
    fun search() {
        val rows = progressRows(listOf(p("c", "Seated cable row", 30.0, 12, 0, grip = "Wide grip").copy(brand = "Technogym"), p("c", "Leg press", 60.0, 12, 0)), listOf("c"))
        assertEquals(listOf("Seated cable row (wide grip)"), rows.filter { it.matches("wide") }.map { it.label })
        assertEquals(listOf("Seated cable row (wide grip)"), rows.filter { it.matches("technogym") }.map { it.label })
        assertEquals(listOf("Leg press"), rows.filter { it.matches("quads") }.map { it.label })
        assertEquals(2, rows.count { it.matches("") })
    }

    @Test
    fun monthSummaryCountsThisMonthOnly() {
        val pts = listOf(
            p("c", "Leg press", 60.0, 12, 40), p("c", "Leg press", 65.0, 12, 2), // up and a best, this month
            p("c", "Row", 40.0, 12, 3), // new this month
            p("c", "Curl", 10.0, 12, 60), p("c", "Curl", 12.0, 12, 45), // up, but last month
        )
        val rows = progressRows(pts, listOf("c"))
        assertEquals(MonthSummary(bests = 1, up = 1, new = 1), monthSummary(rows, listOf("c"), now, utc))
        assertEquals(listOf("Leg press"), rows.filter { it.hadBest(listOf("c"), now, utc) }.map { it.label })
        // Rows built for both of you count only the chosen person.
        val both = progressRows(pts + p("g", "Row", 20.0, 12, 1), listOf("c", "g"))
        assertEquals(MonthSummary(bests = 1, up = 1, new = 1), monthSummary(both, listOf("c"), now, utc))
    }

    @Test
    fun personalBestsInOnePassMatchTheSlowCheck() {
        val pts = listOf(
            p("c", "Leg press", 60.0, 12, 40), p("c", "Leg press", 65.0, 12, 20), p("c", "Leg press", 62.5, 12, 10),
            p("c", "Leg press", 70.0, 12, 2), p("g", "Leg press", 40.0, 12, 30), p("g", "Leg press", 45.0, 12, 5),
            p("c", "Leg press", 90.0, 12, 1, setup = "other"),
        )
        assertEquals(pts.filter { isPersonalBest(it, pts) }.toSet(), personalBests(pts))
    }
}
