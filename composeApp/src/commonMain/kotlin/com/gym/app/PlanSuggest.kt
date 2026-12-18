package com.gym.app

import kotlinx.datetime.TimeZone

/*
 * "Suggest a plan": a plan built around the muscles you've trained least lately. Plain rules, no
 * AI: count each person's finished sets per muscle over the last few weeks (from ProgressPoints;
 * for both of you, whoever trained each muscle least), take the least trained muscles, and pick exercises for them, ones you already do first.
 * Muscles from the last couple of workouts are rested, so it doesn't suggest them again straight away.
 *
 * Legs, back and shoulders are split into finer targets (quads, hamstrings, …): a plan for legs goes
 * for the least trained of them, and only the targets you just trained rest. A group whose main part
 * lags far behind (hamstrings next to quads) counts as only as trained as that part, so plenty of
 * squats and calf raises don't hide the gap.
 *
 * Each set counts in full for the part it mainly works and as half a set for the parts it also works
 * ([alsoWorks]): a row also counts for biceps and rear delts, a kickback for hamstrings.
 */

/** Muscles a suggested plan can focus on (cardio and "Other" are left out). */
val PLANNED_MUSCLES = listOf(
    Muscle.Legs, Muscle.Back, Muscle.Chest, Muscle.Glutes,
    Muscle.Shoulders, Muscle.Triceps, Muscle.Biceps, Muscle.Core,
)

/** The part of a muscle group an exercise mostly works, e.g. hamstrings for a leg curl. */
enum class Target(val label: String, val region: Muscle) {
    Quads("Quads", Muscle.Legs),
    Hamstrings("Hamstrings", Muscle.Legs),
    Calves("Calves", Muscle.Legs),
    Adductors("Adductors", Muscle.Legs),
    Lats("Lats", Muscle.Back),
    UpperBack("Upper back", Muscle.Back),
    LowerBack("Lower back", Muscle.Back),
    Chest("Chest", Muscle.Chest),
    Glutes("Glutes", Muscle.Glutes),
    Abductors("Abductors", Muscle.Glutes),
    FrontDelts("Front delts", Muscle.Shoulders),
    SideDelts("Side delts", Muscle.Shoulders),
    RearDelts("Rear delts", Muscle.Shoulders),
    Triceps("Triceps", Muscle.Triceps),
    Biceps("Biceps", Muscle.Biceps),
    Abs("Abs", Muscle.Core),
    Obliques("Obliques", Muscle.Core),
    ;

    companion object {
        fun of(region: Muscle): List<Target> = entries.filter { it.region == region }
    }
}

/**
 * The parts of a group that should stay roughly level; the others (calves, adductors, abductors, lower back) get
 * plenty of work from the main lifts, so falling behind there isn't a gap worth a plan.
 */
val MAIN_PARTS: Map<Muscle, List<Target>> = mapOf(
    Muscle.Legs to listOf(Target.Quads, Target.Hamstrings),
    Muscle.Back to listOf(Target.Lats, Target.UpperBack),
    Muscle.Shoulders to listOf(Target.FrontDelts, Target.SideDelts, Target.RearDelts),
    Muscle.Core to listOf(Target.Abs, Target.Obliques),
)

/** How much each set counts for a part an exercise also works (see [alsoWorks]). */
const val SECONDARY_SHARE = 0.5

/**
 * The parts an exercise works besides its main [target], each counted as [SECONDARY_SHARE] of a set:
 * what you set for your own exercises ([own], by [exerciseKey]), otherwise guessed from the name,
 * e.g. rows → biceps and rear delts, squats → glutes, hip thrusts and kickbacks → hamstrings.
 */
fun alsoWorks(name: String, target: Target?, own: Map<String, List<Target>> = emptyMap()): List<Target> {
    own[exerciseKey(name)]?.let { set -> return set.filter { it != target } }
    fun has(vararg words: String) = words.any { it in name.lowercase() }
    return when (target) {
        Target.Quads -> if (has("squat", "leg press", "lunge", "step-up", "split")) listOf(Target.Glutes) else emptyList()
        Target.Hamstrings -> if (has("romanian", "stiff", "good morning", "deadlift")) listOf(Target.Glutes, Target.LowerBack) else emptyList()
        Target.Glutes -> if (has("thrust", "bridge", "kickback")) listOf(Target.Hamstrings) else emptyList()
        Target.LowerBack -> if (has("deadlift", "rack pull", "extension")) listOf(Target.Hamstrings, Target.Glutes) else emptyList()
        Target.Lats -> if (has("straight-arm", "straight arm", "pullover")) emptyList() else listOf(Target.Biceps)
        Target.UpperBack -> when {
            has("row") -> listOf(Target.Biceps, Target.RearDelts)
            has("face pull") -> listOf(Target.RearDelts)
            else -> emptyList()
        }
        Target.Chest -> if (has("fly", "flye", "crossover", "pec deck", "butterfly")) emptyList() else listOf(Target.Triceps, Target.FrontDelts)
        Target.FrontDelts -> if (has("press", "push")) listOf(Target.Triceps) else emptyList()
        Target.Triceps -> if (has("close-grip", "close grip", "dip")) listOf(Target.Chest) else emptyList()
        else -> emptyList()
    }
}

/**
 * How much a target was trained in the period: finished sets (half for a set that only also worked
 * it), and when it was last trained as the main part (ever).
 */
data class TargetLoad(val target: Target, val sets: Double, val lastAt: Long?)

/**
 * How much a muscle was trained in the period, in all and per [targets] (least trained first).
 * For two people the numbers are [lowest]'s, whoever of them trained it least; null for one person.
 */
data class MuscleLoad(
    val muscle: Muscle,
    val sets: Double,
    val lastAt: Long?,
    val targets: List<TargetLoad> = emptyList(),
    val lowest: String? = null,
    /** Two people with the same number of sets for this muscle (so [lowest] is just the first). */
    val even: Boolean = false,
) {
    /** A main part ([MAIN_PARTS]) with under half the sets of the best trained one, e.g. hamstrings 4 to quads 13. */
    val lagging: TargetLoad?
        get() {
            val main = targets.filter { it.target in MAIN_PARTS[muscle].orEmpty() }
            if (main.size < 2) return null
            val best = main.maxOf { it.sets }
            return main.minWith(byLeastTrained).takeIf { it.sets * 2 < best }
        }

    /** Sets it counts as when picking what to suggest: with a [lagging] part, as if every main part had only its sets. */
    val need: Double
        get() = lagging?.let { minOf(sets, it.sets * MAIN_PARTS.getValue(muscle).size) } ?: sets
}

/** The main part furthest behind in its group (see [MuscleLoad.lagging]), the one with the fewest sets; null when none is. */
fun laggingPart(loads: List<MuscleLoad>): Target? =
    loads.mapNotNull { it.lagging }.minWithOrNull(compareBy({ it.sets }, { it.target.ordinal }))?.target

data class PlanSuggestion(
    val plan: Plan,
    /** The muscles the plan works, least trained first. */
    val focus: List<Muscle>,
    /** Every muscle in [PLANNED_MUSCLES], least trained first. */
    val loads: List<MuscleLoad>,
    val days: Int,
    /** Finished workouts in the period that the sets came from. */
    val workouts: Int,
    /** Muscles left out because they were trained in the last [RECENT_WORKOUTS] workouts. */
    val rested: List<Muscle> = emptyList(),
    /** Targets trained in the last [RECENT_WORKOUTS] workouts (resting, unless nothing else is left). */
    val recent: Set<Target> = emptySet(),
    /** What each plan exercise (by its id) is for. */
    val targets: Map<String, Target> = emptyMap(),
    /** Muscles you picked with a part trained in the last [RECENT_WORKOUTS] workouts: days since. */
    val justTrained: Map<Muscle, Int> = emptyMap(),
)

/** Muscle groups you can build a suggestion around; Arms is biceps and triceps together. */
enum class FocusGroup(val label: String, val muscles: List<Muscle>) {
    Chest("Chest", listOf(Muscle.Chest)),
    Back("Back", listOf(Muscle.Back)),
    Legs("Legs", listOf(Muscle.Legs)),
    Glutes("Glutes", listOf(Muscle.Glutes)),
    Shoulders("Shoulders", listOf(Muscle.Shoulders)),
    Arms("Arms", listOf(Muscle.Biceps, Muscle.Triceps)),
    Core("Core", listOf(Muscle.Core)),
}

/** The muscle usually trained alongside a main one: chest with triceps, back with biceps, … */
fun partnerOf(muscle: Muscle): Muscle? = when (muscle) {
    Muscle.Chest, Muscle.Shoulders -> Muscle.Triceps
    Muscle.Back -> Muscle.Biceps
    Muscle.Legs -> Muscle.Glutes
    Muscle.Glutes -> Muscle.Legs
    else -> null
}

/** Partner muscles for [main] that aren't already in it. */
fun partnersOf(main: Collection<Muscle>): List<Muscle> =
    main.mapNotNull { partnerOf(it) }.filter { it !in main }.distinct().sortedBy { PLANNED_MUSCLES.indexOf(it) }

/** Exercises per main muscle when you pick the focus: 4 for one, 3 each for two or more. */
const val MAIN_EXERCISES = 4
const val PARTNER_EXERCISES = 2

/** Muscles from this many latest workouts get a rest... */
const val RECENT_WORKOUTS = 2

/** ...if those workouts were within this many days. */
const val REST_DAYS = 4

/** The muscle an exercise is filed under: built-in catalogue first, then your own exercises. */
fun muscleOf(name: String, own: Map<String, Muscle> = emptyMap()): Muscle? =
    Catalog.find(name)?.muscle ?: own[exerciseKey(name)]

/** Whether a catalogue exercise mostly works [part] (any exercise when [part] is null), for the catalogue's part chips. */
fun inPart(ex: CatalogExercise, part: Target?): Boolean = part == null || targetOf(ex.name, ex.muscle) == part

/** Core exercises for the obliques, by name: rotation, anti-rotation and side bending. */
val OBLIQUE_WORDS = arrayOf(
    "oblique", "twist", "pallof", "woodchop", "wood chop", "side plank", "side bend", "windmill",
    "suitcase", "figure 8", "rotation", "landmine 180",
)

/** The [Target] an exercise works, from its catalogue (or your own) muscle and its name. */
fun targetOf(name: String, own: Map<String, Muscle> = emptyMap()): Target? = targetOf(name, muscleOf(name, own))

/**
 * The [Target] for an exercise filed under [muscle], guessed from its name for legs, glutes, back and
 * shoulders ("Calf leg press" → calves, "Shrug" → upper back), so your own exercises get one too.
 * Cardio and "Other" have none.
 */
fun targetOf(name: String, muscle: Muscle?): Target? {
    fun has(vararg words: String) = words.any { it in name.lowercase() }
    // Twisting, resisting a twist, and bending (or not bending) sideways: obliques. The rest of core: abs.
    if (muscle == Muscle.Core && has(*OBLIQUE_WORDS)) return Target.Obliques
    if (muscle in listOf(Muscle.Legs, Muscle.Glutes, Muscle.Back, Muscle.Shoulders)) {
        when {
            has("calf") -> return Target.Calves
            has("adduct") -> return Target.Adductors
            has("abduct", "clamshell", "band walk", "monster walk", "fire hydrant") -> return Target.Abductors
            has("leg curl", "hamstring", "romanian", "stiff-leg", "stiff leg", "single-leg deadlift", "good morning") -> return Target.Hamstrings
            has("rear delt", "reverse pec", "reverse fly") -> return Target.RearDelts
            has("lateral raise", "side raise", "upright row") -> return Target.SideDelts
            has("pulldown", "pull-down", "pull-up", "pullup", "chin-up", "chinup", "pullover", "high row") -> return Target.Lats
            has("back extension", "hyperextension", "rack pull") -> return Target.LowerBack
            muscle == Muscle.Back && has("deadlift") -> return Target.LowerBack
            has("row", "shrug", "face pull") -> return Target.UpperBack
            muscle == Muscle.Legs && has("squat", "leg press", "lunge", "leg extension", "step-up") -> return Target.Quads
        }
    }
    return when (muscle) {
        Muscle.Legs -> Target.Quads
        Muscle.Back -> Target.UpperBack
        Muscle.Shoulders -> Target.FrontDelts
        Muscle.Glutes -> Target.Glutes
        Muscle.Chest -> Target.Chest
        Muscle.Triceps -> Target.Triceps
        Muscle.Biceps -> Target.Biceps
        Muscle.Core -> Target.Abs
        Muscle.FullBody, Muscle.Other, null -> null
    }
}

/**
 * Targets worked in the last [count] workouts of [members] that finished within [withinDays] of
 * [now]. Either partner's workouts count, so "Both of us" rests what either of you just trained.
 */
fun recentTargets(
    points: List<ProgressPoint>,
    members: List<String>,
    now: Long,
    own: Map<String, Muscle> = emptyMap(),
    count: Int = RECENT_WORKOUTS,
    withinDays: Int = REST_DAYS,
): Set<Target> {
    val mine = points.filter { it.uid in members && it.sets > 0 }
    val recent = mine.groupBy { it.workoutId }.mapValues { (_, p) -> p.maxOf { it.at } }
        .entries.sortedByDescending { it.value }.take(count)
        .filter { it.value >= now - withinDays * 86_400_000L }.map { it.key }.toSet()
    return mine.filter { it.workoutId in recent }.mapNotNull { targetOf(it.exercise, own) }.toSet()
}

/** A muscle rests when at least half its targets were just trained (all of it, for a single one). */
fun resting(muscle: Muscle, recent: Set<Target>): Boolean {
    val targets = Target.of(muscle)
    return targets.isNotEmpty() && targets.count { it in recent } * 2 >= targets.size
}

private val byLeastTrained = compareBy<TargetLoad>({ it.sets }, { it.lastAt ?: Long.MIN_VALUE }, { it.target.ordinal })

/**
 * Sets per muscle for [members] since [from], least trained first. Ties go to the muscle trained
 * longest ago (never trained counts as longest), then to [PLANNED_MUSCLES] order.
 * With two people, each muscle counts the one who trained it least (and their parts), so a gap
 * either of you has shows up instead of being filled by the other's sets. When it was last trained
 * is still by either of you.
 */
fun muscleLoads(
    points: List<ProgressPoint>,
    members: List<String>,
    from: Long,
    own: Map<String, Muscle> = emptyMap(),
    /** Your own exercises' [alsoWorks] settings. */
    ownAlso: Map<String, List<Target>> = emptyMap(),
): List<MuscleLoad> {
    val done = points.filter { it.uid in members && it.sets > 0 }.map { it to targetOf(it.exercise, own) }
    val setsBy = done.filter { it.first.at >= from }.flatMap { (p, t) -> creditsOf(p, t, ownAlso) }
        .groupBy({ it.first }, { it.second }).mapValues { (_, n) -> n.sum() }
    val lastBy = done.groupBy { it.second }.mapValues { (_, p) -> p.maxOf { it.first.at } }
    return PLANNED_MUSCLES.map { m ->
        val parts = Target.of(m)
        val totals = members.associateWith { u -> parts.sumOf { setsBy[u to it] ?: 0.0 } }
        val lowest = members.minBy { totals.getValue(it) }
        val targets = parts.map { t -> TargetLoad(t, setsBy[lowest to t] ?: 0.0, lastBy[t]) }.sortedWith(byLeastTrained)
        val two = members.size > 1
        MuscleLoad(
            m, targets.sumOf { it.sets }, targets.mapNotNull { it.lastAt }.maxOrNull(), targets,
            lowest.takeIf { two }, even = two && totals.values.distinct().size == 1,
        )
    }.sortedWith(compareBy<MuscleLoad>({ it.sets }, { it.lastAt ?: Long.MIN_VALUE }, { PLANNED_MUSCLES.indexOf(it.muscle) }))
}

/** What one progress point counts for: (person to part) with its sets, the main part in full and the rest at [SECONDARY_SHARE]. */
internal fun creditsOf(p: ProgressPoint, main: Target?, ownAlso: Map<String, List<Target>>): List<Pair<Pair<String, Target>, Double>> =
    listOfNotNull(main?.let { (p.uid to it) to p.sets.toDouble() }) +
        alsoWorks(p.exercise, main, ownAlso).map { (p.uid to it) to p.sets * SECONDARY_SHARE }

/**
 * Suggests a plan for [members] (one person, or both partners together) from their [points].
 * [focusCount] least-trained muscles get [perMuscle] exercises each, spread over the muscle's least
 * trained targets. Exercises you've done before come first (most recent first), then catalogue ones
 * using the equipment you use most. [variant] rotates to other exercises ("Other exercises").
 * With [chosen] muscles, the plan is built around those instead ([MAIN_EXERCISES] each), plus
 * [PARTNER_EXERCISES] for each partner muscle ([partnerOf]) when [withPartner].
 * Null when there's no history yet.
 */
fun suggestPlan(
    points: List<ProgressPoint>,
    members: List<String>,
    now: Long,
    own: List<CatalogExercise> = emptyList(),
    days: Int = 56,
    focusCount: Int = 3,
    perMuscle: Int = 2,
    sets: Int = 3,
    reps: Int = 10,
    warmUp: Circuit = Circuit(),
    mobility: Circuit = Circuit(),
    variant: Int = 0,
    chosen: Collection<Muscle> = emptyList(),
    withPartner: Boolean = true,
    tz: TimeZone = TimeZone.currentSystemDefault(),
    makeId: () -> String = ::newId,
): PlanSuggestion? {
    val mine = points.filter { it.uid in members }
    if (mine.isEmpty()) return null
    val ownMuscles = own.associate { exerciseKey(it.name) to it.muscle }
    val from = now - days * 86_400_000L
    // Least needed first: a group with a lagging main part ranks by that part, not its total; on a
    // tie, the one with fewer sets in all (a muscle never trained beats one with a part behind).
    val ownAlso = own.mapNotNull { e -> e.alsoWorks?.let { exerciseKey(e.name) to it } }.toMap()
    val loads = muscleLoads(points, members, from, ownMuscles, ownAlso).sortedWith(
        compareBy<MuscleLoad>({ it.need }, { it.sets }, { it.lastAt ?: Long.MIN_VALUE }, { PLANNED_MUSCLES.indexOf(it.muscle) }),
    )
    // Skip what was just trained; if that leaves too few, top up with the least trained of those.
    val recent = recentTargets(points, members, now, ownMuscles)
    // Picked muscles first (main, then partners); otherwise the least trained that aren't resting.
    val main = chosen.distinct().sortedBy { PLANNED_MUSCLES.indexOf(it) }
    val partners = if (withPartner) partnersOf(main) else emptyList()
    val (rest, fresh) = loads.partition { resting(it.muscle, recent) }
    val focus = if (main.isNotEmpty()) main + partners else (fresh + rest).take(focusCount).map { it.muscle }
    val rested = if (main.isNotEmpty()) emptyList() else rest.map { it.muscle }.filter { it !in focus }
    fun countFor(m: Muscle) = when {
        main.isEmpty() -> perMuscle
        m in main -> if (main.size == 1) MAIN_EXERCISES else MAIN_EXERCISES - 1
        else -> PARTNER_EXERCISES
    }

    // When each exercise was last done, and how often each kind of equipment is used.
    val lastDone = mine.groupBy { it.exerciseKey }.mapValues { (_, p) -> p.maxOf { it.at } }
    val equipmentUse = mine.mapNotNull { p -> (Catalog.find(p.exercise) ?: own.firstOrNull { exerciseKey(it.name) == p.exerciseKey })?.equipment }
        .groupingBy { it }.eachCount()
    val library = (Catalog.exercises + own).distinctBy { exerciseKey(it.name) }
    fun candidates(t: Target) = library.filter { targetOf(it.name, it.muscle) == t }.sortedWith(
        compareByDescending<CatalogExercise> { lastDone[exerciseKey(it.name)] ?: Long.MIN_VALUE }
            .thenByDescending { equipmentUse[it.equipment] ?: 0 },
    )

    val order = if (main.isNotEmpty()) focus else focus.sortedBy { PLANNED_MUSCLES.indexOf(it) }
    val picked = order.flatMap { m ->
        // The muscle's least trained targets, leaving out the ones just trained while others are left.
        // A muscle you picked keeps them, after the others, so the plan still covers all of it.
        // A lagging main part goes first, so the plan works on the gap that put the muscle in it.
        val load = loads.first { it.muscle == m }
        // Then the main parts (quads and hamstrings before calves and adductors), least trained first.
        val mainParts = MAIN_PARTS[m].orEmpty()
        val targets = load.targets.map { it.target }
            .sortedWith(compareBy({ it != load.lagging?.target }, { mainParts.isNotEmpty() && it !in mainParts }))
            .let { all -> if (m in main) all.sortedBy { it in recent } else all.filter { it !in recent }.ifEmpty { all } }
            .map { it to candidates(it) }.filter { it.second.isNotEmpty() }
        if (targets.isEmpty()) return@flatMap emptyList()
        // Spread the exercises over the targets, least trained first.
        val counts = IntArray(targets.size).also { c -> repeat(countFor(m)) { c[it % targets.size]++ } }
        targets.indices.filter { counts[it] > 0 }.flatMap { i ->
            val (t, list) = targets[i]
            val start = (variant * counts[i]) % list.size
            (list.drop(start) + list.take(start)).take(counts[i]).map { it to t }
        }
    }
    if (picked.isEmpty()) return null

    val exercises = picked.map { (ex, t) -> PlanExercise(id = makeId(), name = ex.name, sets = sets, reps = reps) to t }
    val plan = Plan(
        id = makeId(),
        name = planName(order),
        exercises = exercises.map { it.first },
        updatedAt = now,
        warmUp = warmUp.copy(health = emptyMap()),
        mobility = mobility.copy(health = emptyMap()),
    )
    val workouts = mine.filter { it.at >= from }.map { it.workoutId }.distinct().size
    val justTrained = main.filter { m -> Target.of(m).any { it in recent } }.mapNotNull { m ->
        // Calendar days, so last night's workout is "1 day ago" this morning.
        loads.first { it.muscle == m }.lastAt?.let { m to (localDate(now, tz).toEpochDays() - localDate(it, tz).toEpochDays()).toInt() }
    }.toMap()
    return PlanSuggestion(plan, focus, loads, days, workouts, rested, recent, exercises.associate { it.first.id to it.second }, justTrained)
}

/** "Back, Biceps & Glutes" */
fun planName(muscles: List<Muscle>): String {
    val labels = muscles.map { it.label }
    return if (labels.size <= 1) labels.firstOrNull().orEmpty()
    else labels.dropLast(1).joinToString(", ") + " & " + labels.last()
}
