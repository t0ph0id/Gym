package com.gym.app

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class UnlikelyWeightTest {
    private fun set(id: String, weight: Double?, done: Boolean = true) =
        WorkoutSet(id = id, exerciseId = "e", uid = "tester", order = 0, weight = weight, reps = 10, done = done)

    @Test
    fun typingSlipsAreDoubted() {
        assertEquals(UnlikelyWeight(2252.5, 22.5), unlikelyWeight(2252.5, 22.5)) // the one that got through
        assertNotNull(unlikelyWeight(225.0, 22.5))
        assertNotNull(unlikelyWeight(52.5, 25.0)) // swapped digits
        assertNotNull(unlikelyWeight(900.0, 90.0))
    }

    @Test
    fun ordinaryJumpsAreNot() {
        assertNull(unlikelyWeight(null, 20.0))
        assertNull(unlikelyWeight(40.0, 20.0)) // doubled, but only 20 kg
        assertNull(unlikelyWeight(20.0, 0.0))
        assertNull(unlikelyWeight(120.0, 90.0)) // 30 kg, but not half as much again
        assertNull(unlikelyWeight(10.0, 90.0)) // lighter is always fine
    }

    @Test
    fun withoutHistoryOnlyAHugeWeightIsDoubted() {
        assertNull(unlikelyWeight(200.0, null))
        assertNotNull(unlikelyWeight(2252.5, null))
    }

    @Test
    fun mostSoFarCoversEverySetupAndTodaysTickedSets() {
        val memory = WeightMemory(
            mapOf(
                "tester" to LastWeights(
                    weights = mapOf("pec deck@home" to 15.0, "reverse pec deck@home" to 99.0),
                    best = mapOf("pec deck@home@technogym" to 17.5, "pec deck~iso@oerlikon" to 20.0),
                ),
                "partner" to LastWeights(best = mapOf("pec deck@home" to 80.0)),
            ),
            "home",
        )
        val now = set("now", 2252.5)
        assertEquals(20.0, memory.mostSoFar("tester", "Pec deck", now, listOf(now)))
        assertEquals(25.0, memory.mostSoFar("tester", "Pec deck", now, listOf(now, set("a", 25.0), set("b", 60.0, done = false))))
        assertNull(memory.mostSoFar("tester", "Leg press", now, listOf(now)))
    }
}
