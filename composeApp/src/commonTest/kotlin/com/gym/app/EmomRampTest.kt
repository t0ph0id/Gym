package com.gym.app

import com.gym.app.state.carryWeight
import com.gym.app.state.emomSetsForAll
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** An EMOM starts from last time's build-up, round by round, not from its last weight throughout. */
class EmomRampTest {
    private val lastTime = listOf(82.5, 82.5, 82.5, 85.0, 85.0, 85.0, 85.0, 87.5, 87.5, 87.5, 90.0, 90.0, 90.0, 90.0, 90.0)
    private val memory = WeightMemory(
        mapOf("me" to LastWeights(weights = mapOf("deadlift@home" to 90.0), last = mapOf("deadlift@home" to Performance(lastTime.map { SetRecord(it, 3) }, 1)))),
        "home",
    )
    private var n = 0

    private fun dl(sets: Int, emom: Int? = 60) = WorkoutExercise(id = "dl", name = "Deadlift", targetSets = sets, targetReps = 3, emomSeconds = emom)
    private fun workout(e: WorkoutExercise) = Workout(id = "w", gymId = "home", exercises = listOf(e))
    private fun fresh(e: WorkoutExercise) = memory.newSets(workout(e), e, listOf("me"), "me", 2) { "s${n++}" }
    private fun more(sets: List<WorkoutSet>, e: WorkoutExercise, count: Int) =
        emomSetsForAll(sets, listOf("me"), count, 3, e, "me", 2, { "s${n++}" }, ramp = { memory.ramp(it, workout(e), e.copy(emomSeconds = 60)) }) { 90.0 }

    @Test
    fun startsFromLastTimesBuildUp() {
        assertEquals(lastTime, fresh(dl(15)).map { it.weight })
        assertEquals(lastTime.take(10), fresh(dl(10)).map { it.weight }, "fewer rounds: the first ones")
        assertEquals(lastTime + 90.0 + 90.0, fresh(dl(17)).map { it.weight }, "more rounds: stays at the last weight")
        assertEquals(List(4) { 90.0 }, fresh(dl(4, emom = null)).map { it.weight }, "not an EMOM: the remembered weight, as before")
    }

    @Test
    fun addedRoundsCarryOnAlongIt() {
        val sets = fresh(dl(10))
        assertEquals(List(5) { 90.0 }, more(sets, dl(10), 15).added.map { it.weight })
        // Changed by hand: added rounds follow your own last set instead.
        val own = sets.map { it.copy(weight = 80.0) }
        assertEquals(List(2) { 80.0 }, more(own, dl(10), 12).added.map { it.weight })
    }

    @Test
    fun turningEmomOnFillsItIn() {
        val plain = fresh(dl(3, emom = null))
        val r = more(plain, dl(3, emom = null), 5)
        assertEquals(listOf(82.5, 82.5, 82.5), r.changed.map { it.second.weight })
        assertEquals(listOf(85.0, 85.0), r.added.map { it.weight })
        // Not over weights you typed, nor once you've started.
        assertTrue(more(plain.map { it.copy(weight = 60.0) }, dl(3, emom = null), 3).changed.isEmpty())
        assertTrue(more(plain.mapIndexed { i, s -> s.copy(done = i == 0) }, dl(3, emom = null), 3).changed.isEmpty())
    }

    @Test
    fun tickingAlongItLeavesTheLaterRoundsAlone() {
        val sets = fresh(dl(15))
        val ramp = memory.ramp("me", workout(dl(15)), dl(15))
        // Round 10 (87.5): all later ones are 90, and must stay so.
        assertTrue(carryWeight(sets[9].copy(done = true), sets, ramp).isEmpty())
        // Staying lighter from round 11 on moves the rest.
        assertEquals(4, carryWeight(sets[10].copy(done = true, weight = 87.5), sets, ramp).size)
    }

    @Test
    fun longSetListsAreGrouped() {
        val done = Performance(lastTime.map { SetRecord(it, 3) }, 1)
        assertEquals("3 × (82.5×3) · 4 × (85×3) · 3 × (87.5×3) · 5 × (90×3)", done.summary())
        assertEquals("80×10 · 80×10 · 80×10", Performance(List(3) { SetRecord(80.0, 10) }, 1).summary())
    }
}
