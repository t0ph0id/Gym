package com.gym.app

import kotlinx.datetime.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ExportTest {

    private val sample = GymExport(
        exportedAt = 1_765_000_000_000,
        pair = Partnership(id = "p1", members = listOf("a", "b"), names = mapOf("a" to "Tester", "b" to "Partner")),
        plans = listOf(Plan(id = "pl", name = "Legs", exercises = listOf(PlanExercise(id = "e", name = "Plank", hold = true)))),
        workouts = listOf(
            WorkoutExport(
                Workout(id = "w1", name = "Legs", exercises = listOf(WorkoutExercise(id = "x", name = "Leg press", oneSide = true)), startedAt = 1, finishedAt = 2),
                listOf(WorkoutSet(id = "s1", exerciseId = "x", uid = "a", weight = 80.0, reps = 10, done = true)),
            ),
        ),
        lastWeights = mapOf("a" to LastWeights(weights = mapOf("leg press~iso@home" to 80.0))),
        machineNotes = mapOf("a" to mapOf("leg press@home" to "seat 4")),
        progress = listOf(ProgressPoint(id = "w1_a_x", uid = "a", exercise = "Leg press", oneSide = true, topWeight = 80.0, topReps = 10, sets = 1)),
    )

    @Test
    fun exportReadsBackTheSame() {
        assertEquals(sample, gymExportFromJson(sample.toJson()))
    }

    @Test
    fun oneSideKeepsItsStoredNameInTheFile() {
        // Same field names as in Firestore, so the file matches what the app stores.
        val json = sample.toJson()
        assertTrue("\"isometric\": true" in json)
        assertTrue("\"hold\": true" in json)
    }

    @Test
    fun fileIsNamedByDate() {
        assertEquals("gym-backup-2026-12-10.json", exportFileName(1_796_896_800_000, TimeZone.UTC))
    }
}
