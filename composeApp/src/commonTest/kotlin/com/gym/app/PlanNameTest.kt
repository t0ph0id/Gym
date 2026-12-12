package com.gym.app

import kotlin.test.Test
import kotlin.test.assertEquals

class PlanNameTest {
    @Test
    fun namesAPlanAfterItsMainMuscles() {
        assertEquals(
            "Chest & Triceps",
            planNameFor(listOf("Chest press machine", "Incline dumbbell press", "Pec deck", "Overhead cable extension", "Triceps pushdown")),
        )
        assertEquals(
            "Back & Biceps",
            planNameFor(listOf("Seated cable row", "Lat pulldown", "Face pull", "Cable curl", "Dumbbell curl")),
        )
        assertEquals("Legs", planNameFor(listOf("Leg press", "Lying leg curl", "Calf leg press")))
    }

    @Test
    fun manyMusclesIsFullBodyAndCardioOnlyIsCardio() {
        assertEquals("Full body", planNameFor(listOf("Leg press", "Lat pulldown", "Chest press machine", "Shoulder press machine")))
        assertEquals("Cardio", planNameFor(listOf("Elliptical")))
        assertEquals("Workout", planNameFor(listOf("Something made up")))
    }

    @Test
    fun aNameAlreadyUsedGetsANumber() {
        assertEquals("Legs 2", planNameFor(listOf("Leg press"), taken = listOf("legs")))
        assertEquals("Legs 3", planNameFor(listOf("Leg press"), taken = listOf("Legs", "Legs 2")))
    }
}
