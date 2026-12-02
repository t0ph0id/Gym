package com.gym.app

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class MachineLinksTest {
    private val chris = "chris"
    private val a = "hip adduction machine@oerlikon@technogym"
    private val b = "hip adduction machine@wiedikon@technogym"
    private val c = "hip adduction machine@altstetten@matrix"
    private val add = WorkoutExercise("x", "Hip adduction machine", 3, 10, brand = "Technogym")

    @Test
    fun linkingAndUnlinking() {
        val linked = relinkMachines(emptyMap(), emptyList(), listOf(b, a))
        assertEquals(mapOf(a to a, b to a), linked)
        assertEquals(setOf(a, b), sameMachine(b, linked))
        assertEquals(setOf(c), sameMachine(c, linked))
        // Adding a third, then taking the group's first key out: the rest stay linked.
        val three = relinkMachines(linked, setOf(a, b), listOf(a, b, c))
        assertEquals(setOf(a, b, c), sameMachine(c, three))
        val two = relinkMachines(three, setOf(a, b, c), listOf(b, c))
        assertEquals(setOf(b, c), sameMachine(c, two))
        assertEquals(setOf(a), sameMachine(a, two))
        // Linked without a brand: the gym's branded setup is covered too.
        val plain = relinkMachines(emptyMap(), emptyList(), listOf(a, "hip adduction machine@wiedikon"))
        assertEquals(a, linkedSetup(b, plain))
        assertTrue(a in sameMachine(b, plain))
        // Ticking fewer than two unlinks.
        assertTrue(relinkMachines(two, setOf(b, c), listOf(b)).isEmpty())
    }

    @Test
    fun linkedSetupsShareProgress() {
        fun point(key: String, gym: String, at: Long, w: Double) = ProgressPoint(
            id = "$gym$at", workoutId = "w$at", uid = chris, exercise = "Hip adduction machine", exerciseKey = "hip adduction machine",
            setupKey = key, gymId = gym, brand = "Technogym", at = at, topWeight = w, topReps = 10, sets = 3,
        )
        val points = listOf(point(a, "oerlikon", 1, 50.0), point(b, "wiedikon", 2, 55.0))
        val links = relinkMachines(emptyMap(), emptyList(), listOf(a, b))
        // Apart: a new machine. Linked: up 5 kg on the same machine, and a new best.
        assertEquals(TrendKind.NewSetup, progressRows(points, listOf(chris)).single().people.getValue(chris).trend.kind)
        val row = progressRows(points.withLinks(links), listOf(chris)).single().people.getValue(chris)
        assertEquals(Trend(TrendKind.Up, "↑ 5 kg"), row.trend)
        assertTrue(row.best)
    }

    @Test
    fun linkedMachineSharesTheLatestWeightAndBest() {
        val memory = LastWeights(
            weights = mapOf(a to 50.0, b to 40.0),
            last = mapOf(a to Performance(listOf(SetRecord(50.0, 10)), at = 200), b to Performance(listOf(SetRecord(40.0, 10)), at = 100)),
            best = mapOf(a to 50.0, b to 40.0),
        )
        val atWiedikon = Workout(id = "w", gymId = "wiedikon", exercises = listOf(add), startedAt = 300)
        val links = relinkMachines(emptyMap(), emptyList(), listOf(a, b))
        // Not linked: Wiedikon's own 40 kg. Linked: the 50 kg from Oerlikon, used more recently.
        assertEquals(40.0, WeightMemory(mapOf(chris to memory), "oerlikon").weight(chris, atWiedikon, add))
        val linked = WeightMemory(mapOf(chris to memory), "oerlikon", links = links)
        assertEquals(50.0, linked.weight(chris, atWiedikon, add))
        assertEquals(200, linked.lastTime(chris, atWiedikon, add)?.at)
        // 45 kg at Wiedikon beats its own best (40) but not the machine's (50): no personal best.
        val sets = (0..2).map { WorkoutSet(id = "s$it", exerciseId = "x", uid = chris, order = it, weight = 45.0, reps = 10, done = true) }
        assertTrue(linked.finish(atWiedikon, sets, now = 300).prs.isEmpty())
        assertEquals(listOf("Hip adduction machine"), WeightMemory(mapOf(chris to memory), "oerlikon").finish(atWiedikon, sets, now = 300).prs[chris])
    }
}
