package com.gym.app

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class MemoryRepairTest {
    private fun perf(vararg sets: Pair<Double?, Int>) = Performance(sets.map { SetRecord(it.first, it.second) }, at = 1)
    private fun point(uid: String, key: String, top: Double?, reps: Int = 10, hold: Boolean = false) =
        ProgressPoint(id = "$uid$key$top", uid = uid, setupKey = key, topWeight = top, topReps = reps, hold = hold)

    @Test
    fun wipedWeightsComeBackFromLastTime() {
        val stored = LastWeights(
            weights = mapOf("deadlift@home" to 80.0),
            last = mapOf(
                "deadlift@home" to perf(70.0 to 10, 80.0 to 2),
                "lat pulldown@home@technogym" to perf(40.0 to 12, 45.0 to 12, 45.0 to 10),
                "plank~hold@home" to perf(null to 30), // no weight: nothing to pre-fill
            ),
        )
        val missing = missingMemory(stored, emptyList(), "chris")
        // Only what's missing, from the last set with a weight (as finishing stores it).
        assertEquals(mapOf("lat pulldown@home@technogym" to 45.0), missing.weights)
        assertTrue(missing.last.isEmpty())
    }

    @Test
    fun wipedBestsComeBackFromProgressAndOnlyRaise() {
        val stored = LastWeights(best = mapOf("deadlift@home" to 90.0, "leg press@home" to 60.0))
        val points = listOf(
            point("chris", "deadlift@home", 80.0), // lower than stored: kept at 90
            point("chris", "leg press@home", 80.0), // higher: raised
            point("chris", "lat pulldown@home", 40.0),
            point("chris", "lat pulldown@home", 45.0),
            point("chris", "plank~hold@home", null, reps = 45, hold = true), // a hold's best is its seconds
            point("tester", "lat pulldown@home", 99.0), // someone else's
        )
        val missing = missingMemory(stored, points, "chris")
        assertEquals(mapOf("leg press@home" to 80.0, "lat pulldown@home" to 45.0, "plank~hold@home" to 45.0), missing.best)
    }

    @Test
    fun nothingMissingMeansNothingToWrite() {
        val stored = LastWeights(weights = mapOf("a@home" to 10.0), last = mapOf("a@home" to perf(10.0 to 10)), best = mapOf("a@home" to 10.0))
        val missing = missingMemory(stored, listOf(point("chris", "a@home", 10.0)), "chris")
        assertEquals(LastWeights(), missing)
    }

    @Test
    fun aFinishWithTheSameWeightsChangesOnlyLastTime() {
        // Why the save merges each part only when it has entries: here weights and bests are empty,
        // and merging those empty maps used to wipe the stored ones.
        val before = LastWeights(weights = mapOf("a@home" to 10.0), last = mapOf("a@home" to perf(10.0 to 10)), best = mapOf("a@home" to 10.0))
        val after = before.copy(last = mapOf("a@home" to perf(10.0 to 12)))
        val changes = after.changesSince(before)
        assertTrue(changes.weights.isEmpty() && changes.best.isEmpty())
        assertEquals(1, changes.last.size)
    }
}
