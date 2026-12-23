package com.gym.app

import kotlinx.datetime.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals

class RankDaysTest {
    private val day = 86_400_000L
    private val utc = TimeZone.UTC
    private val now = 40 * day + 12 * 3_600_000L
    private val me = "me"

    private fun workout(name: String, onDay: Int, vararg exercises: String) = Workout(
        id = "$name-$onDay", name = name, startedAt = onDay * day + 36_000_000L, finishedAt = onDay * day + 39_600_000L,
        exercises = exercises.mapIndexed { i, n -> WorkoutExercise(id = "e$i", name = n) },
    )

    /** One progress record per exercise of [w], [sets] sets each. */
    private fun points(w: Workout, sets: Int = 4) = w.exercises.map {
        ProgressPoint(id = "${w.id}_${it.id}", workoutId = w.id, uid = me, exercise = it.name, exerciseKey = exerciseKey(it.name), at = w.finishedAt!!, sets = sets)
    }

    // Like Chris's December: legs yesterday, back two days ago, legs/shoulders two weeks ago.
    private val legsShoulders = workout("Legs / Shoulders", 26, "Smith squat", "Lying leg curl", "Lateral raise", "Reverse pec deck")
    private val chest = workout("Chest & Triceps", 30, "Chest press machine", "Pec deck", "Triceps pushdown")
    private val shoulders = workout("Shoulders", 31, "Seated dumbbell press", "Lateral raise", "Rear delt fly")
    private val back = workout("Back & Biceps", 38, "Seated cable row", "Lat pulldown", "Cable curl")
    private val legs = workout("Legs & Glutes", 39, "Leg press", "Lying leg curl", "Calf raise", "Glute kickback machine")
    private val all = listOf(legsShoulders, chest, shoulders, back, legs)

    private fun ranked(extraShoulderSets: Int = 0): List<RankedDay> {
        val pts = all.flatMap { points(it) } +
            if (extraShoulderSets > 0) points(workout("Extra", 20, "Lateral raise"), extraShoulderSets) else emptyList()
        return rankDays(yourDays(all, me, now, utc), pts, listOf(me), now, tz = utc)
    }

    @Test
    fun restingDaysGoLastEvenWhenDoneLongAgo() {
        val r = ranked()
        val names = r.map { it.day.name }
        // Legs yesterday and back two days ago, so those days rest, oldest or not.
        assertEquals(setOf("Chest & Triceps", "Shoulders"), names.take(2).toSet())
        assertEquals(setOf("Legs / Shoulders", "Back & Biceps", "Legs & Glutes"), names.drop(2).toSet())
        val legsShouldersDay = r.single { it.day.name == "Legs / Shoulders" }
        assertEquals(true, legsShouldersDay.resting.contains(Muscle.Legs))
        assertEquals("Legs trained yesterday", legsShouldersDay.reason)
    }

    @Test
    fun theLeastTrainedRestedDayComesFirst() {
        // Chest and Shoulders both rested; chest had fewer sets, so it's first.
        val r = ranked(extraShoulderSets = 6)
        assertEquals("Chest & Triceps", r.first().day.name)
        assertEquals("least trained", r.first().reason)
        assertEquals("Shoulders", r[1].day.name)
    }

    @Test
    fun withoutRecordsItFallsBackToLongestAgo() {
        val r = rankDays(yourDays(all, me, now, utc), emptyList(), listOf(me), now, tz = utc)
        assertEquals(yourDays(all, me, now, utc).map { it.name }, r.map { it.day.name })
        assertEquals(null, r.first().reason, "nothing to say without records")
    }

    @Test
    fun mainMusclesNeedAQuarterOfTheExercises() {
        assertEquals(listOf(Muscle.Back, Muscle.Biceps), mainMuscles(back))
        assertEquals(listOf(Muscle.Chest, Muscle.Triceps), mainMuscles(chest))
    }

    @Test
    fun aDeadliftDayRestsAfterDeadlifts() {
        // Only the lower back was trained, a third of the back, but it's all this day works.
        val deadlifts = workout("Deadlift EMOM", 40, "Deadlift").copy(finishedAt = now - 1)
        val rows = workout("Rows", 20, "Seated cable row", "Lat pulldown")
        val days = listOf(deadlifts, rows)
        val r = rankDays(yourDays(days, me, now, utc), days.flatMap { points(it) }, listOf(me), now, tz = utc)
        assertEquals(listOf("Rows", "Deadlift EMOM"), r.map { it.day.name })
        assertEquals("Back trained today", r.last().reason)
        assertEquals(emptyList(), r.first().resting, "the lats and upper back are fresh")
    }

    @Test
    fun oneOffDaysWaitBehindShowMore() {
        fun d(name: String, times: Int) = RankedDay(TrainingDay(name, chest, 3, times), emptyList(), emptyList(), 0.0)
        val ranked = listOf(d("a", 1), d("b", 3), d("c", 1), d("d", 2), d("e", 1))
        assertEquals(listOf("a", "b", "d"), mainDays(ranked, atLeast = 3).map { it.day.name }, "in the same order")
        assertEquals(ranked, mainDays(ranked), "a short list shows them all")
    }
}
