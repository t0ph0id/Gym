package com.gym.app

import kotlin.test.Test
import kotlin.test.assertEquals

/** Swapping an exercise logged under the wrong name keeps its id (so its sets), setup and circuit. */
class SwapExerciseTest {
    private val twist = WorkoutExercise(id = "a", name = "Russian twist", circuitId = "c")
    private val carry = WorkoutExercise(id = "b", name = "Farmer's carry", targetSets = 4, targetReps = 12, circuitId = "c")

    @Test
    fun renamesOnlyThatExercise() {
        val out = swapName(listOf(twist, carry), "b", " Suitcase carry ")
        assertEquals(listOf(twist, carry.copy(name = "Suitcase carry")), out)
        assertEquals("c", out[1].circuitId)
        assertEquals("b", out[1].id)
    }

    @Test
    fun blankOrUnknownChangesNothing() {
        val list = listOf(twist, carry)
        assertEquals(list, swapName(list, "b", "  "))
        assertEquals(list, swapName(list, "zzz", "Plank"))
    }
}
