package com.gym.app

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The catalogue's part chips (Lats, Quads, …) narrow a muscle group as Muscle balance splits it. */
class CatalogPartsTest {
    private fun names(muscle: Muscle, part: Target?) =
        Catalog.exercises.filter { it.muscle == muscle && inPart(it, part) }.map { it.name }.toSet()

    @Test
    fun latsAreThePullDownsAndPullUps() {
        assertEquals(
            setOf("Pull-up", "Chin-up", "Assisted pull-up", "Lat pulldown", "Straight-arm pulldown"),
            names(Muscle.Back, Target.Lats),
        )
    }

    @Test
    fun everyBackExerciseIsInExactlyOnePart() {
        val all = names(Muscle.Back, null)
        val byPart = Target.of(Muscle.Back).map { names(Muscle.Back, it) }
        assertEquals(all, byPart.flatten().toSet())
        assertEquals(all.size, byPart.sumOf { it.size })
        assertTrue("Seated cable row" in names(Muscle.Back, Target.UpperBack))
        assertTrue("Back extension" in names(Muscle.Back, Target.LowerBack))
    }

    @Test
    fun ownExercisesGetAPartFromTheirName() {
        val own = CatalogExercise("Cable pullover", Muscle.Back, Equipment.Cable, custom = true)
        assertTrue(inPart(own, Target.Lats))
        assertTrue(inPart(own, null))
        // A high row pulls down and back: lats, though its name says row.
        assertTrue(inPart(CatalogExercise("High row machine", Muscle.Back, Equipment.Machine, custom = true), Target.Lats))
        assertTrue(inPart(CatalogExercise("Kettlebell row", Muscle.Back, Equipment.Kettlebell), Target.UpperBack))
        assertTrue(!inPart(CatalogExercise("Leg curl machine", Muscle.Legs, Equipment.Machine), Target.Quads))
    }
}
