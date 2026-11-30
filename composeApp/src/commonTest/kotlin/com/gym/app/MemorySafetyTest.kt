package com.gym.app

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class MemorySafetyTest {
    private val chris = "chris"
    private val row = WorkoutExercise("a", "Seated cable row", 3, 10)

    private fun sets(weight: Double) = (0..2).map { WorkoutSet(id = "s$it", exerciseId = "a", uid = chris, order = it, weight = weight, reps = 10, done = true) }

    @Test
    fun onlyChangedEntriesAreSaved() {
        val before = LastWeights(weights = mapOf("leg press@home" to 60.0, "seated cable row@home" to 30.0))
        val after = before.copy(weights = before.weights + ("seated cable row@home" to 35.0))
        assertEquals(mapOf("seated cable row@home" to 35.0), after.changesSince(before).weights)
        // Nothing loaded yet: everything counts as a change (merged in, so nothing else is lost).
        assertEquals(after.weights, after.changesSince(null).weights)
    }

    @Test
    fun finishWithUnloadedMemoryOnlyWritesThisWorkout() {
        val w = Workout(id = "w", gymId = "home", exercises = listOf(row), startedAt = 1)
        val result = WeightMemory(emptyMap(), "home").finish(w, sets(35.0), now = 10)
        val changes = result.memory.getValue(chris).changesSince(null)
        // Only this workout's keys: merged into the stored record, leg press etc. are untouched.
        assertEquals(setOf("seated cable row@home"), changes.weights.keys)
    }

    @Test
    fun deletingAFinishedWorkoutGoesBackToTheSessionBefore() {
        val earlier = ProgressPoint(id = "old", workoutId = "old", uid = chris, exercise = "Seated cable row", exerciseKey = "seated cable row",
            setupKey = "seated cable row@home", gymId = "home", at = 50, topWeight = 30.0, topReps = 10, sets = 3)
        val w = Workout(id = "w", gymId = "home", exercises = listOf(row), startedAt = 90, finishedAt = 100)
        val atFinish = WeightMemory(mapOf(chris to LastWeights(best = mapOf("seated cable row@home" to 30.0))), "home").finish(w, sets(40.0), now = 100)
        val all = atFinish.progress + earlier
        // What deleting does: work the workout out again as if it had no exercises.
        val r = WeightMemory(atFinish.memory, "home").refinish(w.copy(exercises = emptyList()), emptyList(), all)
        val after = WeightMemory(r.memory, "home")
        val next = Workout(id = "n", gymId = "home", startedAt = 200)
        assertEquals(30.0, after.weight(chris, next, row))
        assertEquals(Performance(listOf(SetRecord(30.0, 10)), 50), after.lastTime(chris, next, row))
        assertEquals(30.0, r.memory.getValue(chris).best["seated cable row@home"])
        assertEquals(atFinish.progress.map { it.id }, r.deleteIds)
        // With no earlier session the exercise is forgotten.
        val r2 = WeightMemory(atFinish.memory, "home").refinish(w.copy(exercises = emptyList()), emptyList(), atFinish.progress)
        assertNull(WeightMemory(r2.memory, "home").weight(chris, next, row))
        assertNull(r2.memory.getValue(chris).best["seated cable row@home"])
    }
}
