package com.gym.app

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/*
 * Firestore layout
 *
 * users/{uid}                                   UserProfile
 * invites/{code}                                Invite -> which partnership a 6-letter code joins
 * partnerships/{pid}                            Partnership (the two training partners)
 * partnerships/{pid}/plans/{planId}             Plan
 * partnerships/{pid}/workouts/{workoutId}       Workout
 * partnerships/{pid}/workouts/{wid}/sets/{id}   WorkoutSet (one doc per set, so both phones can
 *                                               edit different sets at the same time without clobbering)
 * partnerships/{pid}/lastWeights/{uid}          LastWeights (pre-fills next session's weights)
 * partnerships/{pid}/exercises/{id}             CustomExercise (your own additions to the catalogue)
 * partnerships/{pid}/gyms/{id}                  GymLocation ("home" is created automatically)
 * partnerships/{pid}/machineNotes/{uid}         MachineNotes (seat/pad settings per machine)
 * partnerships/{pid}/progress/{wid_uid_exId}    ProgressPoint (one per person per exercise per workout)
 * partnerships/{pid}/exercisePhotos/{customId}  ExercisePhoto (photo for one of your own exercises)
 * partnerships/{pid}/recipes/{id}              Recipe (a shared link to a recipe)
 */

@Serializable
data class UserProfile(
    val uid: String = "",
    val name: String = "",
    val partnershipId: String? = null,
    /** Rest timer length after ticking a set; 0 = off. */
    val restSeconds: Int = 90,
    /** The pair code you're joining with. The security rules check it, so it's saved before joining. */
    val joinCode: String? = null,
)

@Serializable
data class Invite(val partnershipId: String = "")

@Serializable
data class Partnership(
    val id: String = "",
    val code: String = "",
    val members: List<String> = emptyList(),
    val names: Map<String, String> = emptyMap(),
    /** Where you normally train; new workouts default to it. */
    val homeGymId: String = HOME_GYM_ID,
    /** True once the default gym has been created, so deleting it later doesn't bring it back. */
    val gymsSeeded: Boolean = false,
    /** Sets × reps given to an exercise when it's added to a plan or workout (shared by the pair). */
    val defaultSets: Int = 3,
    val defaultReps: Int = 10,
    /**
     * The same machine at more than one gym: setup key (as in [weightKeys]) → its group (the group's
     * first key). Linked setups share progress, personal bests and last weights.
     */
    val machineLinks: Map<String, String> = emptyMap(),
) {
    /**
     * Whether [uid] should make a new invite code: their partner left, which blanks it. The one who
     * stays picks it, so the one who left never knows it.
     */
    fun needsCode(uid: String): Boolean = code.isEmpty() && members == listOf(uid)
}

/** A gym you train at, and the machine brands it has (weights differ between brands). */
@Serializable
data class GymLocation(
    val id: String = "",
    val name: String = "",
    val brands: List<String> = emptyList(),
)

const val HOME_GYM_ID = "home"
val DEFAULT_HOME_GYM = GymLocation(HOME_GYM_ID, "Our gym", listOf("Technogym", "gym80"))
val BRAND_SUGGESTIONS = listOf(
    "Technogym", "gym80", "Life Fitness", "Hammer Strength", "Matrix", "Cybex", "Precor", "Panatta", "Nautilus", "Hoist",
)

@Serializable
data class PlanExercise(
    val id: String = "",
    val name: String = "",
    val sets: Int = 3,
    val reps: Int = 10,
    /** Preferred machine brand, e.g. "gym80"; null = not specified. */
    val brand: String? = null,
    /**
     * Done one side at a time (one arm or leg), logged as weight × reps. Stored as "isometric",
     * the flag's first name, which was only ever used to mean this, so old data needs no change.
     */
    @SerialName("isometric")
    val oneSide: Boolean = false,
    /** A timed hold (plank, wall sit): the reps are seconds held, and the best is the longest. */
    val hold: Boolean = false,
    /** Grip or handle, e.g. "Wide grip" or "V-handle"; null = not set. Weights are kept per grip. */
    val grip: String? = null,
    /** Done as an EMOM: a set at the start of every this many seconds, one round per set; null = off. */
    val emomSeconds: Int? = null,
    /**
     * Done as a circuit with the exercises next to it that share this id: one set of each in turn,
     * then round again. null = on its own.
     */
    val circuitId: String? = null,
)

/**
 * A plan's or workout's Warm-up or Cool-down section: a list of moves (exercise names, usually from
 * [MobilityCatalog]) done as a circuit, [rounds] times. Only minutes are logged for them (cardio).
 */
@Serializable
data class Circuit(
    val exercises: List<String> = emptyList(),
    val rounds: Int = 1,
    /** Minutes per move, keyed by [exerciseKey] of its name; e.g. "elliptical" -> 10. Mostly cardio. */
    val minutes: Map<String, Int> = emptyMap(),
    /** Calories and heart rate per move, when its minutes came from a watch session; same keys. */
    val health: Map<String, HealthStats> = emptyMap(),
) {
    val isEmpty: Boolean get() = exercises.isEmpty()

    fun minutesFor(name: String): Int? = minutes[exerciseKey(name)]

    fun healthFor(name: String): HealthStats? = health[exerciseKey(name)]

    /**
     * With [name]'s minutes set, or cleared when null. Typed minutes drop any watch figures, which
     * belonged to the old minutes; [stats] gives the new ones (from a watch session).
     */
    fun withMinutes(name: String, value: Int?, stats: HealthStats? = null): Circuit {
        val key = exerciseKey(name)
        return copy(
            minutes = if (value == null) minutes - key else minutes + (key to value),
            health = if (value == null || stats == null || stats.isEmpty) health - key else health + (key to stats),
        )
    }

    /** Without the move at [index] (and its minutes, unless the same move is in it twice). */
    fun without(index: Int): Circuit {
        val name = exercises.getOrNull(index) ?: return this
        val rest = exercises.filterIndexed { i, _ -> i != index }
        val key = exerciseKey(name)
        if (rest.any { exerciseKey(it) == key }) return copy(exercises = rest)
        return copy(exercises = rest, minutes = minutes - key, health = health - key)
    }

    /** Minutes over all rounds. */
    val totalMinutes: Int get() = exercises.sumOf { minutesFor(it) ?: 0 } * rounds
}

@Serializable
data class Plan(
    val id: String = "",
    val name: String = "",
    val exercises: List<PlanExercise> = emptyList(),
    val updatedAt: Long = 0,
    /** Done before the exercises. */
    val warmUp: Circuit = Circuit(),
    /** Done after the exercises. */
    val mobility: Circuit = Circuit(),
)

@Serializable
data class WorkoutExercise(
    val id: String = "",
    val name: String = "",
    val targetSets: Int = 3,
    val targetReps: Int = 10,
    /** Set when this exercise was done at a different gym from the rest of the workout. */
    val gymId: String? = null,
    /** Machine brand used, e.g. "Technogym". */
    val brand: String? = null,
    /**
     * Done one side at a time (one arm or leg), logged as weight × reps. Stored as "isometric",
     * the flag's first name, which was only ever used to mean this, so old data needs no change.
     */
    @SerialName("isometric")
    val oneSide: Boolean = false,
    /** A timed hold (plank, wall sit): the reps are seconds held, and the best is the longest. */
    val hold: Boolean = false,
    /** Grip or handle, e.g. "Wide grip" or "V-handle"; null = not set. Weights are kept per grip. */
    val grip: String? = null,
    /** Done as an EMOM: a set at the start of every this many seconds, one round per set; null = off. */
    val emomSeconds: Int? = null,
    /**
     * Done as a circuit with the exercises next to it that share this id: one set of each in turn,
     * then round again. null = on its own.
     */
    val circuitId: String? = null,
)

@Serializable
data class Workout(
    val id: String = "",
    val planId: String? = null,
    val name: String = "",
    /** null on workouts from before gyms existed = the home gym. */
    val gymId: String? = null,
    val exercises: List<WorkoutExercise> = emptyList(),
    val startedAt: Long = 0,
    val finishedAt: Long? = null,
    /** New personal bests set in this workout: uid -> exercise names. Filled in at finish. */
    val prs: Map<String, List<String>> = emptyMap(),
    /** Copied from the plan when the workout starts. */
    val warmUp: Circuit = Circuit(),
    val mobility: Circuit = Circuit(),
    /**
     * Who's training in it. Empty = both partners (every workout from before "Just me" existed).
     * A "Just me" workout lists one person; the other can join later.
     */
    val people: List<String> = emptyList(),
    /** Calories and heart rate for the whole visit, from each person's watch: uid -> figures. */
    val health: Map<String, HealthStats> = emptyMap(),
) {
    val isSolo: Boolean get() = people.size == 1

    /** [pair] (me first) narrowed to the people in this workout, keeping the order. */
    fun peopleIn(pair: List<String>): List<String> = if (people.isEmpty()) pair else pair.filter { it in people }

    fun includes(member: String): Boolean = people.isEmpty() || member in people
}

/**
 * Figures from a watch (via Health Connect): calories and heart rate. [uid] is whose watch, since a
 * shared warm-up can be filled in by either of you.
 */
@Serializable
data class HealthStats(
    val kcal: Int? = null,
    val avgBpm: Int? = null,
    val maxBpm: Int? = null,
    val uid: String = "",
) {
    val isEmpty: Boolean get() = kcal == null && avgBpm == null && maxBpm == null

    /** "48 kcal · avg 132 bpm" (max too with [withMax]) */
    fun label(withMax: Boolean = false): String = listOfNotNull(
        kcal?.let { "$it kcal" },
        avgBpm?.let { t("avg {0} bpm", it) },
        maxBpm?.takeIf { withMax }?.let { t("max {0}", it) },
    ).joinToString(" · ")
}

@Serializable
data class WorkoutSet(
    val id: String = "",
    val exerciseId: String = "",
    /** Whose set this is. Either partner may edit it. */
    val uid: String = "",
    val order: Int = 0,
    val weight: Double? = null,
    val reps: Int? = null,
    val done: Boolean = false,
    val updatedBy: String = "",
    val updatedAt: Long = 0,
    /**
     * A warm-up set (lighter, before the working sets): kept in the workout but left out of personal
     * bests, last weights, progress, muscle balance and EMOM rounds. Ordered from [WARM_UP_ORDER].
     */
    val warmUp: Boolean = false,
) {
    /** Ticked and a working set: what stats count. */
    val counts: Boolean get() = done && !warmUp
}

/** Warm-up sets are ordered from here up, so they sort before the working sets (0, 1, 2...). */
const val WARM_UP_ORDER = -1000

/** An exercise one of you added that isn't in the built-in [Catalog]; shared by the pair. */
@Serializable
data class CustomExercise(
    val id: String = "",
    val name: String = "",
    /** [Muscle] enum name */
    val muscle: String = "Other",
    /** [Equipment] enum name */
    val equipment: String = "Other",
    /** [Target] enum names of the parts it also works (half a set each); null = guessed from the name. */
    val alsoWorks: List<String>? = null,
)

/**
 * Photo for one of your own exercises: a small JPEG (longest side 800 px), base64 in Firestore so
 * it syncs like everything else without needing Firebase Storage. Doc id = the CustomExercise id.
 */
@Serializable
data class ExercisePhoto(val jpegBase64: String = "")

@Serializable
data class LastWeights(
    /** Working weight to pre-fill, keyed by [weightKeys]. */
    val weights: Map<String, Double> = emptyMap(),
    /** What was actually done last time, for the "Last time" line; keyed by [weightKeys]. */
    val last: Map<String, Performance> = emptyMap(),
    /** Heaviest top set ever, per exact setup (most specific [weightKeys] key), for personal bests. */
    val best: Map<String, Double> = emptyMap(),
)

/**
 * Only the entries of this [LastWeights] that are new or different from [before], to save with a
 * merge: a finish then can't wipe entries this phone hadn't loaded yet (or that changed elsewhere).
 */
/*
 * One part of [LastWeights], merged into the stored record on its own when it has entries. A merge
 * never sends an empty map: Firestore would replace the stored map with it (see finishWorkout).
 */
@Serializable
data class WeightsPart(val weights: Map<String, Double>)

@Serializable
data class LastPart(val last: Map<String, Performance>)

@Serializable
data class BestPart(val best: Map<String, Double>)

/** What saving [LastWeights] changes merges in: each part only when it has entries, else null. */
data class LastWeightsMerge(val weights: WeightsPart?, val last: LastPart?, val best: BestPart?) {
    val isEmpty: Boolean get() = weights == null && last == null && best == null
}

fun LastWeights.toMerge() = LastWeightsMerge(
    weights = WeightsPart(weights).takeIf { weights.isNotEmpty() },
    last = LastPart(last).takeIf { last.isNotEmpty() },
    best = BestPart(best).takeIf { best.isNotEmpty() },
)

fun LastWeights.changesSince(before: LastWeights?): LastWeights = LastWeights(
    weights = weights.filter { (k, v) -> before?.weights?.get(k) != v },
    last = last.filter { (k, v) -> before?.last?.get(k) != v },
    best = best.filter { (k, v) -> before?.best?.get(k) != v },
)

/**
 * One person's result for one exercise in one finished workout. Stored in
 * partnerships/{pid}/progress so the Progress charts don't need to read every workout's sets.
 */
@Serializable
data class ProgressPoint(
    val id: String = "",
    val workoutId: String = "",
    val uid: String = "",
    val exercise: String = "",
    val exerciseKey: String = "",
    /** Gym + brand + type, as in [weightKeys]; charts compare like with like. */
    val setupKey: String = "",
    val gymId: String = "",
    val brand: String? = null,
    /** One side at a time; stored as "isometric", see [WorkoutExercise.oneSide]. */
    @SerialName("isometric")
    val oneSide: Boolean = false,
    /** A timed hold: [topReps] are seconds. */
    val hold: Boolean = false,
    val grip: String? = null,
    val at: Long = 0,
    val topWeight: Double? = null,
    val topReps: Int? = null,
    val volume: Double = 0.0,
    val sets: Int = 0,
)

/** Per-person machine settings ("seat 4, back pad 2"), keyed like [weightKeys]. One doc per person. */
@Serializable
data class MachineNotes(val notes: Map<String, String> = emptyMap())

/** One set as remembered for "Last time". */
@Serializable
data class SetRecord(val weight: Double? = null, val reps: Int? = null)

/** The sets one person did for an exercise in their most recent workout with it. */
@Serializable
data class Performance(val sets: List<SetRecord> = emptyList(), val at: Long = 0)

fun exerciseKey(name: String) = name.trim().lowercase()

/**
 * Keys under which a working weight is remembered, most specific first: same gym and brand, then
 * same gym. Weights are never carried between gyms, since machines differ.
 */
fun weightKeys(name: String, gymId: String, brand: String?, oneSide: Boolean = false, grip: String? = null, hold: Boolean = false): List<String> {
    // One-side versions, holds and other grips use different loads, so they're remembered apart.
    // "~iso" is one side's marker from when the flag was called isometric; kept so old keys still match.
    val key = exerciseKey(name) + (if (oneSide) "~iso" else "") + (if (hold) "~hold" else "") + (gripKey(grip)?.let { "~$it" } ?: "")
    return listOfNotNull(brand?.let { "$key@$gymId@${it.trim().lowercase()}" }, "$key@$gymId")
}

/** Setup keys of the same machine as [key] (itself included), from [Partnership.machineLinks]. */
fun sameMachine(key: String, links: Map<String, String>): Set<String> {
    val group = groupOf(key, links) ?: return setOf(key)
    return links.filterValues { it == group }.keys + key
}

/** The key progress uses for a setup: its group's when it's linked, else its own. */
fun linkedSetup(key: String, links: Map<String, String>): String = groupOf(key, links) ?: key

/**
 * A setup's link group. A link made without a brand ("exercise@gym") also covers that gym's branded
 * setups, so picking the brand later still matches.
 */
private fun groupOf(key: String, links: Map<String, String>): String? =
    links[key] ?: key.split("@").takeIf { it.size > 2 }?.let { links[it[0] + "@" + it[1]] }

/** Equipment that's the same at every gym: a 20 kg dumbbell is 20 kg anywhere. */
val FREE_WEIGHTS = setOf(Equipment.Barbell, Equipment.Dumbbell, Equipment.Kettlebell, Equipment.Bodyweight)

/** Whether an exercise uses free weights (catalogue first, then your own exercises' equipment). */
fun isFreeWeight(name: String, own: Map<String, Equipment> = emptyMap()): Boolean =
    (Catalog.find(name)?.equipment ?: own[exerciseKey(name)]) in FREE_WEIGHTS

/** The gym-wide key for a setup ("exercise@gym", without the brand). */
fun gymLevel(setupKey: String): String = setupKey.split("@").take(2).joinToString("@")

/** The current gym's setup [key] linked to [other] (joining its group), or unlinked when [other] is null. */
fun linkSetup(links: Map<String, String>, key: String, other: String?): Map<String, String> {
    val mine = setOf(key, gymLevel(key))
    if (other == null) return relinkMachines(links, mine, emptyList())
    val group = sameMachine(other, links)
    return relinkMachines(links, mine + group, group + key)
}

/** A setup key's exercise version: name + one side / hold + grip, without the gym and brand. */
fun versionOf(setupKey: String): String = setupKey.substringBefore("@")

/** Where a free-weight exercise's sessions at every gym meet. */
private const val ANY_GYM = "@any"

/**
 * What [setupKey] counts as when sessions are compared: linked setups share their group's key, and a
 * free-weight exercise has one key at every gym. The one rule for bests, charts and trends.
 */
fun machineKey(exercise: String, setupKey: String, links: Map<String, String>, freeWeight: (String) -> Boolean): String =
    if (freeWeight(exercise)) versionOf(setupKey) + ANY_GYM else linkedSetup(setupKey, links)

/**
 * Progress points with linked setups merged, so charts, trends and bests treat them as one machine.
 * Free-weight exercises ([freeWeight]) are merged across all gyms automatically.
 */
fun List<ProgressPoint>.withLinks(links: Map<String, String>, freeWeight: (String) -> Boolean = { false }): List<ProgressPoint> = map { p ->
    val key = machineKey(p.exercise, p.setupKey, links, freeWeight)
    if (key == p.setupKey) p else p.copy(setupKey = key)
}

/**
 * [links] with [old] (a group being edited) replaced by [keys] as one machine; fewer than two keys
 * just unlinks. Groups left with a single setup are dropped.
 */
fun relinkMachines(links: Map<String, String>, old: Collection<String>, keys: Collection<String>): Map<String, String> {
    val touched = old.toSet() + keys
    val rest = links.filterKeys { it !in touched }
    val kept = rest.filterValues { g -> rest.values.count { it == g } > 1 }
    // A group's id is one of its keys; renumber any group whose id was taken out.
    val renamed = kept.entries.groupBy { it.value }.flatMap { (g, e) ->
        val ids = e.map { it.key }
        val id = if (g in ids) g else ids.min()
        ids.map { it to id }
    }.toMap()
    val group = keys.distinct()
    return if (group.size < 2) renamed else renamed + group.associateWith { group.min() }
}

/** [grip] normalised for keys ("wide grip"), or null when it isn't set. */
fun gripKey(grip: String?): String? = grip?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }

/** "Cable curl (single handle, one side)": the name plus whatever makes it a different version. */
fun exerciseLabel(name: String, oneSide: Boolean = false, grip: String? = null, hold: Boolean = false): String {
    val extra = listOfNotNull(gripKey(grip), t("one side").takeIf { oneSide }, t("hold").takeIf { hold })
    return if (extra.isEmpty()) name else "$name (${extra.joinToString(", ")})"
}

/** Grips and handles offered as chips; any other can be typed. */
val GRIP_SUGGESTIONS = listOf(
    "Narrow grip", "Wide grip", "Neutral grip", "Underhand", "V-handle", "Rope", "Straight bar", "Single handle",
)

/** A recipe link the pair shares: the page's preview (title, picture, site) plus your own note and tags. */
@Serializable
data class Recipe(
    val id: String = "",
    val url: String = "",
    val title: String = "",
    val site: String = "",
    val imageUrl: String? = null,
    val note: String = "",
    val tags: List<String> = emptyList(),
    val favourite: Boolean = false,
    val addedBy: String = "",
    val addedAt: Long = 0,
    /** [KIND_RECIPE] or [KIND_WARM_UP] (a warm-up routine, e.g. an Instagram reel). */
    val kind: String = KIND_RECIPE,
    /** For warm-ups: the muscles it's for ([Muscle] names, e.g. "Shoulders"). */
    val muscles: List<String> = emptyList(),
) {
    val isWarmUp: Boolean get() = kind == KIND_WARM_UP
}

const val KIND_RECIPE = "recipe"
const val KIND_WARM_UP = "warmup"

/** Muscles a saved warm-up can be for. */
val WARM_UP_MUSCLES = PLANNED_MUSCLES + Muscle.FullBody

/**
 * Saved warm-ups for a workout that trains [muscles]: those tagged with one of them, plus full-body
 * ones. Favourites first, then newest.
 */
fun warmUpsFor(links: List<Recipe>, muscles: Set<Muscle>): List<Recipe> =
    links.filter { r -> r.isWarmUp && r.muscles.any { it in muscles.map(Muscle::name) || it == Muscle.FullBody.name } }
        .sortedWith(compareByDescending<Recipe> { it.favourite }.thenByDescending { it.addedAt })

/** The muscle groups a workout trains (from its exercises; cardio and unknown ones left out). */
fun workoutMuscles(workout: Workout, own: Map<String, Muscle> = emptyMap()): Set<Muscle> =
    workout.exercises.mapNotNull { targetOf(it.name, own)?.region }.toSet()

val RECIPE_TAG_SUGGESTIONS = listOf(
    "Breakfast", "Lunch", "Dinner", "Snack", "Post-workout", "High protein", "Meal prep", "Vegetarian", "Dessert",
)
