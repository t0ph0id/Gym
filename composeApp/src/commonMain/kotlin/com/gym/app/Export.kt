package com.gym.app

import kotlinx.datetime.TimeZone
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/*
 * "Export my data" (Settings): everything the pair has in Firestore as one JSON file, as a backup
 * you keep yourself. Exercise photos are left out (they'd make the file many times bigger).
 */

/** One workout with its sets. */
@Serializable
data class WorkoutExport(val workout: Workout, val sets: List<WorkoutSet>)

@Serializable
data class GymExport(
    val app: String = "Gym",
    /** Bumped if the layout ever changes, so a reader knows what it has. */
    val version: Int = 1,
    val exportedAt: Long = 0,
    val pair: Partnership? = null,
    val gyms: List<GymLocation> = emptyList(),
    val plans: List<Plan> = emptyList(),
    /** Newest first. */
    val workouts: List<WorkoutExport> = emptyList(),
    val customExercises: List<CustomExercise> = emptyList(),
    /** Per person (uid): remembered weights, "Last time" and bests. */
    val lastWeights: Map<String, LastWeights> = emptyMap(),
    /** Per person (uid): machine notes by setup. */
    val machineNotes: Map<String, Map<String, String>> = emptyMap(),
    val progress: List<ProgressPoint> = emptyList(),
    val recipes: List<Recipe> = emptyList(),
)

private val writer = Json { prettyPrint = true; encodeDefaults = true }
private val reader = Json { ignoreUnknownKeys = true }

fun GymExport.toJson(): String = writer.encodeToString(GymExport.serializer(), this)

fun gymExportFromJson(json: String): GymExport = reader.decodeFromString(GymExport.serializer(), json)

/** "gym-backup-2026-12-10.json" */
fun exportFileName(now: Long, tz: TimeZone = TimeZone.currentSystemDefault()): String = "gym-backup-${localDate(now, tz)}.json"
