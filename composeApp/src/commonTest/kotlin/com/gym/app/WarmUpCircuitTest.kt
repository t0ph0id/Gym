package com.gym.app

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WarmUpCircuitTest {
    private val me = "chris"
    private val deadlift = WorkoutExercise(id = "dl", name = "Deadlift", targetSets = 10, targetReps = 2, emomSeconds = 60)

    private fun set(id: String, order: Int, weight: Double, reps: Int, warmUp: Boolean = false, done: Boolean = true) =
        WorkoutSet(id = id, exerciseId = "dl", uid = me, order = order, weight = weight, reps = reps, done = done, warmUp = warmUp)

    private val sets = listOf(
        set("w1", WARM_UP_ORDER, 40.0, 10, warmUp = true),
        set("w2", WARM_UP_ORDER + 1, 50.0, 10, warmUp = true),
        set("s1", 0, 70.0, 2),
        set("s2", 1, 80.0, 2),
    )

    @Test
    fun warmUpsAreLeftOutOfBestsProgressAndLastWeights() {
        val workout = Workout(id = "w", exercises = listOf(deadlift), startedAt = 1)
        val result = WeightMemory(emptyMap(), "home").finish(workout, sets, now = 10)
        val point = result.progress.single()
        assertEquals(2, point.sets)
        assertEquals(80.0, point.topWeight)
        assertEquals(70.0 * 2 + 80.0 * 2, point.volume)
        val last = result.memory.getValue(me).last.values.first()
        assertEquals(listOf(70.0, 80.0), last.sets.map { it.weight })
    }

    @Test
    fun warmUpsSortFirstAndNumbersCountOnlyWorkingSets() {
        val sorted = sets.shuffled().sortedBy { it.order }
        assertEquals(listOf("w1", "w2", "s1", "s2"), sorted.map { it.id })
        assertEquals(0, setNumber(sets[0], sets))
        assertEquals(1, setNumber(sets[2], sets))
        assertEquals(2, setNumber(sets[3], sets))
    }

    @Test
    fun aNewWarmUpGoesAfterTheOthersAndCopiesTheLastOne() {
        val next = newWarmUpSet(sets, deadlift, me, "w3", me, 0) { null }
        assertTrue(next.warmUp)
        assertEquals(WARM_UP_ORDER + 2, next.order)
        assertEquals(50.0, next.weight)
        assertEquals(10, next.reps)
        // The first one: half the working weight, rounded down to 2.5 kg.
        val first = newWarmUpSet(sets.filter { !it.warmUp }, deadlift, me, "w1", me, 0) { null }
        assertEquals(WARM_UP_ORDER, first.order)
        assertEquals(35.0, first.weight)
        assertEquals(WARM_UP_ORDER, orderFor(true, emptyList()))
        assertEquals(2, orderFor(false, sets))
    }

    @Test
    fun aWarmUpTakesMissingNumbersFromWarmUpsOnly() {
        val blank = WorkoutSet(id = "w3", exerciseId = "dl", uid = me, order = WARM_UP_ORDER + 2, warmUp = true, done = true)
        val missing = missingOnTick(blank, sets, bodyweight = false)!!
        assertEquals(50.0, missing.useWeight)
    }

    // ---- circuits ----

    private fun ex(id: String, circuit: String? = null, sets: Int = 4) =
        WorkoutExercise(id = id, name = id, targetSets = sets, targetReps = 10, circuitId = circuit)

    private fun join(list: List<WorkoutExercise>, i: Int, id: String = "new") =
        joinWithNext(list, i, id, { it.circuitId }) { e, c -> e.copy(circuitId = c) }

    private fun leave(list: List<WorkoutExercise>, i: Int) =
        leaveCircuit(list, i, "split", { it.circuitId }) { e, c -> e.copy(circuitId = c) }

    @Test
    fun onlyNeighboursWithTheSameIdAreACircuit() {
        val list = listOf(ex("a", "c"), ex("b", "c"), ex("x"), ex("d", "c"), ex("e", "z"))
        assertEquals(listOf(0..1), circuitRuns(list) { it.circuitId })
        assertNull(circuitAt(list, 3) { it.circuitId })
    }

    @Test
    fun joiningAndLeavingCircuits() {
        val plain = listOf(ex("a"), ex("b"), ex("c"), ex("d"))
        val ab = join(plain, 0)
        assertEquals(listOf("new", "new", null, null), ab.map { it.circuitId })
        val abc = join(ab, 1, "other")
        assertEquals(listOf(0..2), circuitRuns(abc) { it.circuitId })
        // Joining onto an exercise that's already in a circuit takes its whole circuit in.
        val cd = join(plain, 2, "cd")
        val all = join(cd, 1, "b")
        assertEquals(listOf(1..3), circuitRuns(all) { it.circuitId })
        // Out of the middle: a pair either side stays a circuit, a single one doesn't.
        val four = join(join(join(plain, 0), 1), 2)
        val split = leave(four, 1)
        assertEquals(listOf(2..3), circuitRuns(split) { it.circuitId })
        assertNull(split[0].circuitId)
        val five = join(join(join(join(plain + ex("e"), 0), 1), 2), 3)
        assertEquals(listOf(0..1, 3..4), circuitRuns(leave(five, 2)) { it.circuitId })
        assertTrue(circuitRuns(leave(ab, 0)) { it.circuitId }.isEmpty())
    }

    @Test
    fun roundsAndWhereToGoNext() {
        val twist = ex("twist", "c")
        val carry = ex("carry", "c")
        val list = listOf(twist, carry, ex("after"))
        fun s(e: String, order: Int, done: Boolean) = WorkoutSet(id = "$e$order", exerciseId = e, uid = me, order = order, done = done)
        val sets = (0 until 4).flatMap { listOf(s("twist", it, false), s("carry", it, false)) }
        assertEquals(CircuitProgress(1, 4), circuitProgress(list.take(2), sets, me))
        assertEquals(1, nextInCircuit(0..1, 0, list, sets, me))
        // After a round's last exercise, back to the first.
        val oneRound = sets.map { if (it.order == 0) it.copy(done = true) else it }
        assertEquals(CircuitProgress(2, 4), circuitProgress(list.take(2), oneRound, me))
        assertEquals(0, nextInCircuit(0..1, 1, list, oneRound, me))
        // Every round done: nowhere left in the circuit.
        val all = sets.map { it.copy(done = true) }
        assertTrue(circuitProgress(list.take(2), all, me).finished)
        assertNull(nextInCircuit(0..1, 1, list, all, me))
        assertFalse(circuitProgress(list.take(2), oneRound, me).finished)
    }

    @Test
    fun fixingAFinishedWorkoutStillLeavesWarmUpsOut() {
        // Adding the warm-ups afterwards (as for a workout already finished) changes no numbers.
        val workout = Workout(id = "w", exercises = listOf(deadlift), startedAt = 1, finishedAt = 10)
        val memory = WeightMemory(emptyMap(), "home")
        val before = memory.finish(workout, sets.filter { !it.warmUp }, now = 10).progress
        val r = memory.refinish(workout, sets, before)
        assertEquals(before, r.upserts)
        assertTrue(r.deleteIds.isEmpty())
        assertEquals(listOf(70.0, 80.0), r.memory.getValue(me).last.values.first().sets.map { it.weight })
    }

    @Test
    fun aPartnerOnAWarmUpIsShownAsWarmingUp() {
        val workout = Workout(exercises = listOf(deadlift))
        val now = 10_000_000L
        val timed = sets.map { it.copy(done = false, updatedBy = me, updatedAt = 0) }
        // Typing in the second warm-up: "warm-up" (0), not a set number.
        val onWarmUp = timed.map { if (it.id == "w2") it.copy(updatedAt = now - 1000) else it }
        assertEquals(0, positionOf(me, workout, onWarmUp, now)!!.setNumber)
        // Ticked the last warm-up: on to working set 1.
        val warmedUp = timed.map { if (it.id == "w2") it.copy(done = true, updatedAt = now - 1000) else it }
        assertEquals(1, positionOf(me, workout, warmedUp, now)!!.setNumber)
    }

    @Test
    fun warmUpsDontNameTheWorkout() {
        val curl = WorkoutExercise(id = "curl", name = "Biceps curl")
        val workout = Workout(exercises = listOf(deadlift, curl))
        val curls = (0 until 2).map { WorkoutSet(id = "c$it", exerciseId = "curl", uid = me, order = it, done = true) }
        val warmUpsOnly = sets.filter { it.warmUp } + curls
        assertEquals(autoWorkoutName(workout, curls), autoWorkoutName(workout, warmUpsOnly))
    }

    @Test
    fun switchingASetBetweenWarmUpAndWorking() {
        // A working set made a warm-up goes after the warm-ups; a warm-up made working goes last.
        val others = sets.filter { it.id != "s1" }
        assertEquals(WARM_UP_ORDER + 2, orderFor(true, others))
        val withoutW1 = sets.filter { it.id != "w1" }
        assertEquals(2, orderFor(false, withoutW1))
        val moved = sets.map { if (it.id == "w1") it.copy(warmUp = false, order = 2) else it }
        assertEquals(3, setNumber(moved.first { it.id == "w1" }, moved))
    }

    @Test
    fun aCircuitIdIsSavedWhenAddingExercisesMidWorkout() {
        assertEquals("c1", WorkoutExercise(id = "x", circuitId = "c1").toFirestoreMap()["circuitId"])
    }
}
