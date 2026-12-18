package com.gym.app

import com.gym.app.state.EMOM_LEAD_IN_SECONDS
import com.gym.app.state.Emom
import com.gym.app.state.EmomTimer
import com.gym.app.state.formatInterval
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EmomTest {
    @Test
    fun finishingOrDiscardingAWorkoutStopsOnlyItsEmom() {
        val timer = EmomTimer()
        timer.start("w1", "ex1", "Deadlift", 10, 60, now = 0)
        timer.stopFor("w2") // another workout: keeps running
        assertEquals("w1", timer.running.value?.workoutId)
        timer.stopFor("w1")
        assertNull(timer.running.value)
    }

    private val start = 1_000_000L
    private val emom = Emom("w", "e", "Deadlift", startsAt = start, intervalMs = 60_000, rounds = 10)

    @Test
    fun roundsCountFromTheStart() {
        assertEquals(0, emom.round(start - 1))
        assertEquals(1, emom.round(start))
        assertEquals(1, emom.round(start + 59_999))
        assertEquals(2, emom.round(start + 60_000))
        assertEquals(10, emom.round(start + 599_999))
        assertEquals(11, emom.round(start + 600_000))
    }

    @Test
    fun buzzesAtEveryRoundStartThenStops() {
        assertEquals(start, emom.nextBuzz(start - 5_000))
        assertEquals(start + 60_000, emom.nextBuzz(start))
        assertEquals(start + 600_000, emom.nextBuzz(start + 590_000)) // the end
        assertNull(emom.nextBuzz(start + 600_000))
        assertEquals(15_000, emom.leftInRound(start + 45_000))
    }

    @Test
    fun startingGivesALeadInAndSaneLimits() {
        val timer = EmomTimer()
        timer.start("w", "e", "Deadlift", rounds = 0, seconds = 1, now = start)
        val e = timer.running.value!!
        assertEquals(start + EMOM_LEAD_IN_SECONDS * 1000L, e.startsAt)
        assertEquals(1, e.rounds)
        assertEquals(10_000, e.intervalMs)
        timer.stop(onlyIf = e.copy(rounds = 5)) // a different one: still running
        assertEquals(e, timer.running.value)
        timer.stop()
        assertNull(timer.running.value)
    }

    @Test
    fun intervalsReadLikeAClock() {
        assertEquals("1:00", formatInterval(60))
        assertEquals("0:45", formatInterval(45))
        assertEquals("2:30", formatInterval(150))
    }

    @Test
    fun emomIsKeptOnPlansAndWorkoutsAndOldDataHasNone() {
        val json = Json { ignoreUnknownKeys = true }
        assertNull(json.decodeFromString(WorkoutExercise.serializer(), """{"id":"a","name":"Deadlift"}""").emomSeconds)
        val ex = PlanExercise(id = "p", name = "Deadlift", sets = 10, reps = 2, emomSeconds = 60)
        assertEquals(60, json.decodeFromString(PlanExercise.serializer(), json.encodeToString(PlanExercise.serializer(), ex)).emomSeconds)
        assertEquals(60, WorkoutExercise(id = "w", emomSeconds = 60).toFirestoreMap()["emomSeconds"])
    }
}

class EmomStepUpTest {
    private fun set(order: Int, weight: Double?, done: Boolean = false) =
        WorkoutSet(id = "s$order", exerciseId = "e", uid = "me", order = order, weight = weight, reps = 2, done = done)

    @Test
    fun aHeavierTickMovesTheRestUp() {
        val mine = listOf(set(0, 60.0, true), set(1, 60.0, true), set(2, 65.0), set(3, 60.0), set(4, 60.0))
        val changed = com.gym.app.state.carryWeight(mine[2].copy(done = true), mine)
        assertEquals(listOf("s3", "s4"), changed.map { it.first.id })
        assertEquals(listOf(65.0, 65.0), changed.map { it.second.weight })
    }

    @Test
    fun aPlannedRampOrTheSameWeightIsLeftAlone() {
        val ramp = listOf(set(0, 60.0), set(1, 65.0), set(2, 70.0))
        assertEquals(emptyList(), com.gym.app.state.carryWeight(ramp[0].copy(done = true, weight = 62.5), ramp))
        val same = listOf(set(0, 60.0), set(1, 60.0))
        assertEquals(emptyList(), com.gym.app.state.carryWeight(same[0].copy(done = true), same))
    }

    @Test
    fun extendingAddsRoundsWithoutMovingTheClock() {
        val timer = EmomTimer()
        timer.start("w", "e", "Deadlift", rounds = 10, seconds = 60, now = 0)
        val before = timer.running.value!!
        timer.extend(5)
        assertEquals(15, timer.running.value!!.rounds)
        assertEquals(before.startsAt, timer.running.value!!.startsAt)
        timer.extend(100)
        assertEquals(60, timer.running.value!!.rounds)
    }
}

class EmomFlashTest {
    @Test
    fun theBarFlashesForTwoSecondsAtEachRoundStart() {
        val e = Emom("w", "e", "Deadlift", startsAt = 0, intervalMs = 60_000, rounds = 3)
        kotlin.test.assertFalse(e.justStarted(-500)) // lead-in
        kotlin.test.assertTrue(e.justStarted(0))
        kotlin.test.assertTrue(e.justStarted(61_999))
        kotlin.test.assertFalse(e.justStarted(62_000))
        kotlin.test.assertFalse(e.justStarted(180_000)) // over
    }
}

class EmomSetsTest {
    private val ex = WorkoutExercise(id = "dl", name = "Deadlift", targetSets = 4, targetReps = 12, emomSeconds = 30)
    private fun set(order: Int, weight: Double? = 70.0, reps: Int? = 12, done: Boolean = false) =
        WorkoutSet(id = "s$order", exerciseId = "dl", uid = "me", order = order, weight = weight, reps = reps, done = done)
    private fun plan(mine: List<WorkoutSet>, count: Int, reps: Int?, remembered: Double? = 60.0): com.gym.app.state.EmomSets {
        var n = 0
        return com.gym.app.state.emomSets(mine, count, reps, ex, "me", now = 5, newId = { "new${n++}" }) { remembered }
    }

    @Test
    fun repsChangeOnlyTheSetsNotDoneYet() {
        val mine = listOf(set(0, done = true), set(1), set(2, reps = 2))
        val p = plan(mine, count = 3, reps = 2)
        assertEquals(listOf("s1"), p.changed.map { it.first.id }) // done set kept, set already at 2 untouched
        assertEquals(2, p.changed.single().second.reps)
        assertEquals(emptyList(), p.added)
    }

    @Test
    fun roundsAddSetsLikeTheLastOneWithTheNewReps() {
        val p = plan(listOf(set(0), set(1, weight = 80.0)), count = 5, reps = 2)
        assertEquals(listOf(2, 3, 4), p.added.map { it.order })
        assertEquals(listOf(80.0, 80.0, 80.0), p.added.map { it.weight })
        assertEquals(listOf(2, 2, 2), p.added.map { it.reps })
        assertEquals(listOf("new0", "new1", "new2"), p.added.map { it.id })
        assertTrue(p.added.all { it.uid == "me" && it.exerciseId == "dl" && !it.done })
    }

    @Test
    fun noSetsYetStartsFromTheRememberedWeightAndTarget() {
        val p = plan(emptyList(), count = 2, reps = null)
        assertEquals(listOf(60.0, 60.0), p.added.map { it.weight })
        assertEquals(listOf(12, 12), p.added.map { it.reps })
    }

    @Test
    fun fewerRoundsThanSetsNeverRemovesAny() {
        val p = plan(List(6) { set(it) }, count = 3, reps = null)
        assertEquals(emptyList(), p.added)
        assertEquals(emptyList(), p.changed)
    }

    @Test
    fun repeatingAWorkoutKeepsTheEmom() {
        val source = Workout(id = "w", name = "Shoulders", gymId = "home", exercises = listOf(ex), startedAt = 1, finishedAt = 2)
        var n = 0
        val again = repeatOf(source, "w2", "home", null, now = 9) { "id${n++}" }
        assertEquals(30, again.exercises.single().emomSeconds)
    }
}
