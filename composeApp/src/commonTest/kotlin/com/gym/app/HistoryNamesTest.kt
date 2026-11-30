package com.gym.app

import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class HistoryNamesTest {
    private fun ex(id: String, name: String) = WorkoutExercise(id, name, 3, 10)
    private fun sets(ex: String, n: Int, uid: String = "chris", done: Boolean = true) =
        (0 until n).map { WorkoutSet(id = "$ex-$uid-$it", exerciseId = ex, uid = uid, order = it, weight = 20.0, reps = 10, done = done) }

    @Test
    fun namedAfterTheMainMuscles() {
        // Saturday: rows, pulldown and face pulls (back), curls (biceps), a little reverse pec deck.
        val w = Workout(id = "w", exercises = listOf(ex("a", "Lat pulldown"), ex("b", "Seated cable row"), ex("c", "Cable curl"), ex("d", "Reverse pec deck")))
        val s = sets("a", 4) + sets("b", 8) + sets("c", 8) + sets("d", 2) + sets("a", 4, "graciela") + sets("c", 4, "graciela")
        assertEquals("Back & Biceps", autoWorkoutName(w, s))
    }

    @Test
    fun onlyTickedSetsCount() {
        val w = Workout(id = "w", exercises = listOf(ex("a", "Leg press"), ex("b", "Bench press")))
        assertEquals("Legs", autoWorkoutName(w, sets("a", 3) + sets("b", 5, done = false)))
    }

    @Test
    fun ownExercisesAndThreeGroupsAtMost() {
        val w = Workout(id = "w", exercises = listOf(ex("a", "Belt squat"), ex("b", "Hip thrust machine"), ex("c", "Crunch"), ex("d", "Bench press")))
        val own = mapOf("belt squat" to Muscle.Legs, "hip thrust machine" to Muscle.Glutes)
        // Legs 4, glutes 4, core 4, chest 1: chest is under a quarter.
        assertEquals("Legs, Glutes & Core", autoWorkoutName(w, sets("a", 4) + sets("b", 4) + sets("c", 4) + sets("d", 1), own))
    }

    @Test
    fun setLabelKeepsBodyweightAsReps() {
        assertEquals("12 reps", setLabel(null, 12, false))
    }

    @Test
    fun cardioOnlyOrNothing() {
        val cardio = Workout(id = "w", warmUp = Circuit(listOf("Elliptical"), minutes = mapOf("elliptical" to 20)))
        assertEquals("Cardio", autoWorkoutName(cardio, emptyList()))
        assertNull(autoWorkoutName(Workout(id = "w"), emptyList()))
    }

    @Test
    fun weekLabelsShowTheMonthWhereItChanges() {
        val weeks = listOf(LocalDate(2026, 10, 26), LocalDate(2026, 11, 2), LocalDate(2026, 11, 9)).map { CalendarWeek(it, List(7) { 0 }) }
        assertEquals(listOf("26" to "Oct", "2" to "Nov", "9" to null), weekLabels(weeks))
    }
}
