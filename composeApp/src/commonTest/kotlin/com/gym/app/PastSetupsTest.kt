package com.gym.app

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PastSetupsTest {
    private fun point(uid: String, at: Long, gym: String = "evo", brand: String? = null, grip: String? = null, oneSide: Boolean = false, top: Double? = 40.0, name: String = "Lat pulldown") =
        ProgressPoint(id = "$uid$at", uid = uid, exercise = name, exerciseKey = exerciseKey(name), gymId = gym, brand = brand, grip = grip, oneSide = oneSide, at = at, topWeight = top, topReps = 10)

    @Test
    fun setupsAreListedOncePerWayItWasDoneThisGymFirst() {
        val points = listOf(
            point("me", 1, brand = "Technogym", grip = "V-handle", top = 35.0),
            point("me", 5, brand = "technogym ", grip = "v-handle", top = 40.0), // same setup, spelt differently
            point("me", 3, grip = "Wide grip"),
            point("me", 9, gym = "hotel", grip = "Wide grip"),
            point("me", 7, name = "Seated row"),
        )
        val setups = pastSetups(points, "lat Pulldown ", "evo", "me")
        assertEquals(listOf(5L, 3L, 9L), setups.map { it.at })
        assertEquals("v-handle", gripKey(setups[0].grip))
        assertEquals(40.0, setups[0].topWeight)
        assertEquals("hotel", setups[2].gymId)
    }

    @Test
    fun theTopSetShownIsYoursNotYourPartners() {
        val points = listOf(point("me", 1, grip = "Wide grip", top = 40.0), point("tester", 2, grip = "Wide grip", top = 25.0))
        val only = pastSetups(points, "Lat pulldown", "evo", "me").single()
        assertEquals(2L, only.at)
        assertEquals(40.0, only.topWeight)
        val partnerOnly = pastSetups(listOf(point("tester", 2, grip = "Neutral")), "Lat pulldown", "evo", "me").single()
        assertNull(partnerOnly.topWeight)
    }

    @Test
    fun theSetupCopiedWithoutAskingIsTheNewestAtThisGym() {
        val setups = pastSetups(listOf(point("me", 3, grip = "Wide grip"), point("me", 9, gym = "hotel", grip = "Neutral")), "Lat pulldown", "evo", "me")
        assertEquals("Wide grip", defaultSetup(setups, "evo")?.grip)
        assertNull(defaultSetup(setups, "elsewhere"))
        // Free weights are the same anywhere: the newest wherever it was.
        assertEquals("Neutral", defaultSetup(setups, "elsewhere", anyGym = true)?.grip)
    }

    @Test
    fun copyingASetupMatchesItsRememberedWeights() {
        val setup = pastSetups(listOf(point("me", 1, brand = "Technogym", grip = "V-handle", oneSide = true)), "Lat pulldown", "evo", "me").single()
        val ex = WorkoutExercise(id = "e", name = "Lat pulldown").withSetup(setup, "evo", emptyList())
        assertEquals(
            weightKeys("Lat pulldown", "evo", "Technogym", oneSide = true, grip = "V-handle"),
            weightKeys(ex.name, "evo", ex.brand, ex.oneSide, ex.grip, ex.hold),
        )
        // A brand from another gym only if this gym has that machine too.
        assertNull(WorkoutExercise(name = "Lat pulldown").withSetup(setup, "hotel", listOf("Matrix")).brand)
        assertEquals("Technogym", WorkoutExercise(name = "Lat pulldown").withSetup(setup, "hotel", listOf("technogym")).brand)
        // No setup chosen: a fresh one.
        val fresh = ex.withSetup(null, "evo", emptyList())
        assertEquals(listOf(null, null, false), listOf(fresh.brand, fresh.grip, fresh.oneSide))
    }

    @Test
    fun suggestedPlansUseYourUsualSetup() {
        fun p(name: String, gym: String, at: Long, grip: String? = null, brand: String? = null, side: Boolean = false, hold: Boolean = false, reps: Int = 10) =
            ProgressPoint(id = "$name$at", workoutId = "w$at", uid = "me", exercise = name, exerciseKey = exerciseKey(name), gymId = gym, at = at, grip = grip, brand = brand, oneSide = side, hold = hold, topReps = reps, sets = 3)
        val pts = listOf(
            p("Triceps pushdown", "home", 1, grip = "Rope", brand = "Technogym"), p("Triceps pushdown", "other", 5, grip = "Bar", brand = "gym80"),
            p("Cable curl", "other", 5, brand = "gym80", side = true), p("Plank", "home", 3, hold = true, reps = 45),
        )
        val plan = Plan(exercises = listOf("Triceps pushdown", "Cable curl", "Plank", "Leg press").map { PlanExercise(name = it, sets = 3, reps = 10) })
        val (push, curl, plank, press) = plan.withUsualSetups(pts, "home", "me", listOf("Technogym")) { false }.exercises
        assertEquals("Rope" to "Technogym", push.grip to push.brand)
        // Only done elsewhere: how you do it carries over, a machine that isn't here doesn't.
        assertEquals(true to null, curl.oneSide to curl.brand)
        assertEquals(true to 45, plank.hold to plank.reps)
        assertEquals(PlanExercise(name = "Leg press", sets = 3, reps = 10), press)
    }
}
