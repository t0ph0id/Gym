package com.gym.app

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Training together: each person's sets, rounds, warm-ups and memory are kept apart. */
class PartnerWorkoutTest {
    private val chris = "chris"
    private val tester = "tester"
    private val home = "home"

    private fun set(uid: String, ex: String, order: Int, weight: Double? = 20.0, done: Boolean = true, warmUp: Boolean = false) =
        WorkoutSet(id = "$uid-$ex-$order", exerciseId = ex, uid = uid, order = order, weight = weight, reps = 10, done = done, warmUp = warmUp)

    @Test
    fun eachPersonHasTheirOwnCircuitRound() {
        val twist = WorkoutExercise(id = "tw", name = "Russian twist", targetSets = 4, circuitId = "c")
        val carry = WorkoutExercise(id = "ca", name = "Suitcase carry", targetSets = 4, circuitId = "c")
        val list = listOf(twist, carry)
        val sets = (0 until 4).flatMap { i -> listOf(chris, tester).flatMap { u -> listOf(set(u, "tw", i, done = false), set(u, "ca", i, done = false)) } }
            .map { s -> if (s.uid == chris && s.order < 2) s.copy(done = true) else s } // Chris is two rounds in, Tester none
        assertEquals(CircuitProgress(3, 4), circuitProgress(list, sets, chris))
        assertEquals(CircuitProgress(1, 4), circuitProgress(list, sets, tester))
        // Tester ticking their carry goes back to their own first exercise, whatever Chris has done.
        assertEquals(0, nextInCircuit(0..1, 1, list, sets, tester))
    }

    @Test
    fun aPartnersWarmUpsDontRenumberYourSets() {
        val sets = listOf(
            set(tester, "dl", WARM_UP_ORDER, warmUp = true),
            set(tester, "dl", WARM_UP_ORDER + 1, warmUp = true),
            set(chris, "dl", 0), set(chris, "dl", 1),
            set(tester, "dl", 0),
        )
        assertEquals(2, setNumber(sets.first { it.uid == chris && it.order == 1 }, sets))
        assertEquals(1, setNumber(sets.first { it.uid == tester && it.order == 0 }, sets))
        assertEquals(0, setNumber(sets.first { it.uid == tester && it.warmUp }, sets))
    }

    @Test
    fun aNewWarmUpCopiesYourOwnNotYourPartners() {
        val dl = WorkoutExercise(id = "dl", name = "Deadlift", targetSets = 3, targetReps = 5)
        val existing = listOf(
            set(tester, "dl", WARM_UP_ORDER, weight = 20.0, warmUp = true),
            set(chris, "dl", WARM_UP_ORDER, weight = 40.0, warmUp = true),
            set(chris, "dl", 0, weight = 100.0),
        )
        val mine = newWarmUpSet(existing.filter { it.uid == chris }, dl, chris, "n", chris, 1) { null }
        assertEquals(40.0, mine.weight)
        val theirs = newWarmUpSet(existing.filter { it.uid == tester }, dl, tester, "m", chris, 1) { null }
        assertEquals(20.0, theirs.weight)
    }

    @Test
    fun finishingTogetherSavesBothAndWipesNeither() {
        val press = WorkoutExercise(id = "lp", name = "Leg press", targetSets = 2, targetReps = 10)
        val w = Workout(id = "w", name = "Legs", gymId = home, startedAt = 1, exercises = listOf(press))
        // Chris lifts what he did last time (nothing new but "Last time"); Tester goes heavier.
        val before = mapOf(
            chris to LastWeights(weights = mapOf("leg press@home" to 80.0, "lat pulldown@home" to 45.0), best = mapOf("leg press@home" to 80.0)),
            tester to LastWeights(weights = mapOf("leg press@home" to 40.0), best = mapOf("leg press@home" to 40.0)),
        )
        val memory = WeightMemory(before, home)
        val sets = listOf(set(chris, "lp", 0, 80.0), set(chris, "lp", 1, 80.0), set(tester, "lp", 0, 50.0), set(tester, "lp", 1, 50.0))
        val result = memory.finish(w, sets, now = 10)
        for (who in listOf(chris, tester)) {
            val changes = result.memory.getValue(who).changesSince(before[who])
            val m = changes.toMerge()
            assertTrue(m.weights?.weights?.isEmpty() != true && m.best?.best?.isEmpty() != true, "never an empty part for $who")
            // Stored afterwards (Firestore merge: absent parts untouched, parts merged key by key).
            val stored = before.getValue(who)
            val weights = stored.weights + (m.weights?.weights ?: emptyMap())
            assertTrue(weights.keys.containsAll(stored.weights.keys), "$who lost weights")
        }
        assertEquals(50.0, result.memory.getValue(tester).weights["leg press@home"])
        assertEquals(listOf("Leg press"), result.prs[tester])
        assertTrue(chris !in result.prs, "the same weight isn't a best")
    }
}
