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

    @Test
    fun freeWeightsAreSharedAcrossGymsAutomatically() {
        val press = WorkoutExercise("d", "Seated dumbbell press", 3, 10)
        val home = "seated dumbbell press@home"
        val evo = "seated dumbbell press@oerlikon"
        assertTrue(isFreeWeight("Seated dumbbell press"))
        assertTrue(!isFreeWeight("Smith incline bench press"))
        // A third gym: last time's 16 kg from Oerlikon (the latest), and 15 kg isn't a new best.
        val memory = WeightMemory(mapOf(chris to LastWeights(
            weights = mapOf(home to 14.0, evo to 16.0),
            last = mapOf(home to Performance(listOf(SetRecord(14.0, 10)), at = 100), evo to Performance(listOf(SetRecord(16.0, 10)), at = 200)),
            best = mapOf(home to 14.0, evo to 16.0),
        )), "home")
        val third = Workout(id = "w", gymId = "altstetten", exercises = listOf(press), startedAt = 300)
        assertEquals(16.0, memory.weight(chris, third, press))
        assertEquals(200, memory.lastTime(chris, third, press)?.at)
        val sets = (0..2).map { WorkoutSet(id = "s$it", exerciseId = "d", uid = chris, order = it, weight = 15.0, reps = 10, done = true) }
        assertTrue(memory.finish(third, sets, now = 300).prs.isEmpty())
        // Machines still aren't: the Smith press at a new gym starts fresh.
        val smith = WorkoutExercise("s", "Smith incline bench press", 3, 10)
        val smithMemory = WeightMemory(mapOf(chris to LastWeights(weights = mapOf("smith incline bench press@home" to 40.0))), "home")
        assertEquals(null, smithMemory.weight(chris, third.copy(exercises = listOf(smith)), smith))

        // Progress: both gyms' sessions are one setup, so the second one has a trend.
        fun point(key: String, gym: String, at: Long, w: Double) = ProgressPoint(
            id = "$gym$at", workoutId = "w$at", uid = chris, exercise = "Seated dumbbell press", exerciseKey = "seated dumbbell press",
            setupKey = key, gymId = gym, at = at, topWeight = w, topReps = 10, sets = 3,
        )
        val points = listOf(point(home, "home", 1, 14.0), point(evo, "oerlikon", 2, 16.0)).withLinks(emptyMap()) { isFreeWeight(it) }
        assertEquals(Trend(TrendKind.Up, "↑ 2 kg"), progressRows(points, listOf(chris)).single().people.getValue(chris).trend)
    }

    @Test
    fun linkingDuringAWorkoutFillsTheSets() {
        // At Wiedikon for the first time; Oerlikon's Technogym machine last had 50 kg.
        val memory = WeightMemory(mapOf(chris to LastWeights(
            weights = mapOf(a to 50.0, "hip adduction machine@oerlikon" to 50.0),
            last = mapOf(a to Performance(listOf(SetRecord(50.0, 10)), at = 200), "hip adduction machine@oerlikon" to Performance(listOf(SetRecord(50.0, 10)), at = 200)),
        )), "oerlikon")
        val w = Workout(id = "w", gymId = "wiedikon", exercises = listOf(add), startedAt = 300)
        // Offered: Oerlikon's branded setup only (it hides the plain one).
        assertEquals(listOf(a), memory.doneElsewhere(listOf(chris), add.name, "wiedikon", false, null).keys.toList())
        val empty = (0..2).map { WorkoutSet(id = "s$it", exerciseId = "x", uid = chris, order = it, weight = null, reps = 10) }
        val typed = empty[2].copy(weight = 30.0)
        val links = linkSetup(emptyMap(), b, a)
        assertEquals(setOf(a, b), sameMachine(b, links))
        val refilled = memory.relinked(links).refill(w, w, empty.take(2) + typed, chris, 400, previous = memory)
        // The empty sets get 50 kg; the one you typed into is kept.
        assertEquals(listOf(50.0, 50.0), refilled.map { it.weight })
        // Unlinking takes just this gym out.
        assertTrue(linkSetup(links, b, null).isEmpty())
    }
}
