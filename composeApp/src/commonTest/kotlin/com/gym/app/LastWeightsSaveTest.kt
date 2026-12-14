package com.gym.app

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Replays finished workouts through what the app actually saves, against a model of how Firestore
 * merges (checked on the Firestore emulator): a map with entries is merged key by key, but an
 * empty map replaces the stored one. Nothing remembered may ever be lost.
 */
class LastWeightsSaveTest {
    private val chris = "chris"
    private val home = "home"

    /** Firestore's merge of one map field: absent = untouched, empty = replaced, else key by key. */
    private fun <V> mergeField(stored: Map<String, V>, sent: Map<String, V>?): Map<String, V> = when {
        sent == null -> stored
        sent.isEmpty() -> emptyMap()
        else -> stored + sent
    }

    /** What the app writes now: [toMerge]'s parts, each merged on its own. */
    private fun save(stored: LastWeights, changes: LastWeights): LastWeights {
        val m = changes.toMerge()
        return LastWeights(
            weights = mergeField(stored.weights, m.weights?.weights),
            last = mergeField(stored.last, m.last?.last),
            best = mergeField(stored.best, m.best?.best),
        )
    }

    /** What the app wrote before the fix: the whole changes object, empty maps included. */
    private fun oldSave(stored: LastWeights, changes: LastWeights) = LastWeights(
        weights = mergeField(stored.weights, changes.weights),
        last = mergeField(stored.last, changes.last),
        best = mergeField(stored.best, changes.best),
    )

    private fun workout(name: String) = Workout(
        id = "w-$name", name = "Test", gymId = home, startedAt = 1,
        exercises = listOf(WorkoutExercise("ex-$name", name, 2, 10)),
    )

    private fun sets(name: String, vararg weights: Double?) = weights.mapIndexed { i, w ->
        WorkoutSet(id = "$name-$i", exerciseId = "ex-$name", uid = chris, order = i, weight = w, reps = 10, done = true)
    }

    /** Finishes each workout in turn, as finishWorkout does, saving with [write]; returns what's stored. */
    private fun replay(write: (LastWeights, LastWeights) -> LastWeights, vararg sessions: Pair<Workout, List<WorkoutSet>>): List<LastWeights> {
        var stored = LastWeights()
        return sessions.mapIndexed { i, (w, s) ->
            val memory = WeightMemory(mapOf(chris to stored), home)
            val result = memory.finish(w, s, now = (i + 1) * 1000L)
            val changes = result.memory[chris]?.changesSince(memory.lastWeightsOf(chris)) ?: LastWeights()
            stored = write(stored, changes)
            stored
        }.toList()
    }

    // Leg press twice, the second time at the same weights (nothing new to remember but "Last time"),
    // then a bodyweight exercise (no weights at all).
    private val sessions = arrayOf(
        workout("Leg press") to sets("Leg press", 80.0, 80.0),
        workout("Lat pulldown") to sets("Lat pulldown", 45.0, 45.0),
        workout("Leg press") to sets("Leg press", 80.0, 80.0),
        workout("Dead bug") to sets("Dead bug", null, null),
    )

    @Test
    fun nothingRememberedIsEverLost() {
        val states = replay(::save, *sessions)
        for ((before, after) in states.zipWithNext()) {
            assertTrue(after.weights.keys.containsAll(before.weights.keys), "weights lost: ${before.weights.keys - after.weights.keys}")
            assertTrue(after.last.keys.containsAll(before.last.keys), "last time lost: ${before.last.keys - after.last.keys}")
            assertTrue(after.best.keys.containsAll(before.best.keys), "bests lost: ${before.best.keys - after.best.keys}")
        }
        val final = states.last()
        assertEquals(80.0, final.weights["leg press@home"])
        assertEquals(45.0, final.weights["lat pulldown@home"])
        assertEquals(80.0, final.best["leg press@home"])
    }

    @Test
    fun theOldSaveWipedThemSoThisTestWouldHaveCaughtIt() {
        val final = replay(::oldSave, *sessions).last()
        assertTrue(final.weights.isEmpty() || "lat pulldown@home" !in final.weights, "the model should show the old wipe")
    }

    @Test
    fun anEmptyPartIsNeverSent() {
        val m = LastWeights(last = mapOf("a@home" to Performance(listOf(SetRecord(10.0, 10)), 1))).toMerge()
        assertNull(m.weights)
        assertNull(m.best)
        assertEquals(1, m.last?.last?.size)
        assertTrue(LastWeights().toMerge().isEmpty)
    }
}
