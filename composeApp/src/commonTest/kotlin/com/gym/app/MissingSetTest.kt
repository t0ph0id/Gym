package com.gym.app

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class MissingSetTest {
    private fun set(order: Int, weight: Double?, reps: Int?, done: Boolean = false, uid: String = "chris") =
        WorkoutSet(id = "$uid$order", exerciseId = "press", uid = uid, order = order, weight = weight, reps = reps, done = done)

    @Test
    fun missingWeightOffersTheSetBefore() {
        val sets = listOf(set(0, 4.0, 12, true), set(1, 4.0, 12, true), set(2, 5.0, 10, true), set(3, null, 10))
        val m = missingOnTick(sets[3].copy(done = true), sets, bodyweight = false)!!
        assertEquals(true, m.weight)
        assertEquals(false, m.reps)
        assertEquals(5.0, m.useWeight)
        assertNull(m.useReps)
        assertEquals(2, m.from?.order)
    }

    @Test
    fun firstSetBorrowsFromTheNextAndBothCanBeMissing() {
        val sets = listOf(set(0, null, null), set(1, 20.0, 12))
        val m = missingOnTick(sets[0], sets, bodyweight = false)!!
        assertEquals(Pair(20.0, 12), m.useWeight to m.useReps)
        // Nothing to borrow from: still asks, with nothing to offer.
        val alone = missingOnTick(set(0, null, null), listOf(set(0, null, null)), bodyweight = false)!!
        assertNull(alone.from)
        // Your partner's sets aren't borrowed from.
        assertNull(missingOnTick(set(0, null, 10), listOf(set(0, null, 10), set(1, 30.0, 10, uid = "tester")), false)!!.from)
    }

    @Test
    fun noWeightIsFineForBodyweightOrWhenDoneWithoutOnPurpose() {
        val full = set(0, 10.0, 12)
        assertNull(missingOnTick(full, listOf(full), bodyweight = false))
        assertNull(missingOnTick(set(0, null, 15), listOf(set(0, null, 15)), bodyweight = true))
        // An earlier ticked set without weight: this exercise is done without.
        val sets = listOf(set(0, null, 15, true), set(1, null, 15))
        assertNull(missingOnTick(sets[1], sets, bodyweight = false))
        // Reps are still needed.
        assertEquals(true, missingOnTick(set(1, null, null), sets, bodyweight = true)!!.reps)
    }
}
