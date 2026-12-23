package com.gym.app

/**
 * One way an exercise has been done before: its grip, type and machine brand at a gym, with the
 * latest top set. Offered when adding the exercise to a workout, so it matches its history (and
 * pulls in last time's weights) without looking it up in History.
 */
data class PastSetup(
    val gymId: String,
    val brand: String?,
    val oneSide: Boolean,
    val hold: Boolean,
    val grip: String?,
    val at: Long,
    /** Your own latest top set with this setup; null when only your partner has done it. */
    val topWeight: Double?,
    val topReps: Int?,
)

/**
 * The setups [name] has been done with by either of you, from the progress records: those at
 * [gymId] first, newest first within each.
 */
fun pastSetups(points: List<ProgressPoint>, name: String, gymId: String, me: String): List<PastSetup> {
    val key = exerciseKey(name)
    return points
        .filter { (it.exerciseKey.ifEmpty { exerciseKey(it.exercise) }) == key }
        .groupBy { listOf(it.gymId, it.brand?.trim()?.lowercase(), it.oneSide, it.hold, gripKey(it.grip)) }
        .values
        .map { group ->
            val latest = group.maxBy { it.at }
            val mine = group.filter { it.uid == me }.maxByOrNull { it.at }
            PastSetup(
                gymId = latest.gymId,
                brand = latest.brand?.trim()?.takeIf { it.isNotEmpty() },
                oneSide = latest.oneSide,
                hold = latest.hold,
                grip = latest.grip?.trim()?.takeIf { it.isNotEmpty() },
                at = latest.at,
                topWeight = mine?.topWeight,
                topReps = mine?.topReps,
            )
        }
        .sortedWith(compareBy<PastSetup> { it.gymId != gymId }.thenByDescending { it.at })
}

/**
 * The setup to copy without asking: the newest one at [gymId]. Free weights are the same
 * everywhere, so for them ([anyGym]) the newest one at any gym.
 */
fun defaultSetup(setups: List<PastSetup>, gymId: String, anyGym: Boolean = false): PastSetup? =
    setups.filter { anyGym || it.gymId == gymId }.maxByOrNull { it.at }

/**
 * This exercise with [setup]'s grip, type and brand (null = none set). A brand from another gym is
 * kept only if [gymId] has it ([brandsHere]), since a machine that isn't there can't be used.
 */
fun WorkoutExercise.withSetup(setup: PastSetup?, gymId: String, brandsHere: Collection<String>): WorkoutExercise =
    copy(
        oneSide = setup?.oneSide ?: false,
        hold = setup?.hold ?: false,
        grip = setup?.grip,
        brand = setup?.brand?.takeIf { b -> setup.gymId == gymId || brandsHere.any { it.equals(b, ignoreCase = true) } },
    )

/**
 * This plan with each exercise the way you usually do it (grip, one side, hold, brand), so its history
 * and weights match: as last done at [gymId], else anywhere. A hold also takes its last time in
 * seconds, since the plan's reps don't fit it. Exercises never done stay as they are.
 */
fun Plan.withUsualSetups(
    points: List<ProgressPoint>,
    gymId: String,
    me: String,
    brandsHere: Collection<String>,
    freeWeight: (String) -> Boolean,
): Plan = copy(exercises = exercises.map { e ->
    val setups = pastSetups(points, e.name, gymId, me)
    val setup = defaultSetup(setups, gymId, freeWeight(e.name)) ?: setups.firstOrNull() ?: return@map e
    val set = WorkoutExercise(id = e.id, name = e.name).withSetup(setup, gymId, brandsHere)
    e.copy(
        oneSide = set.oneSide, hold = set.hold, grip = set.grip, brand = set.brand,
        reps = if (set.hold) setup.topReps ?: e.reps else e.reps,
    )
})

/** "V-handle · One side · Technogym", or "" when nothing is set. */
fun setupParts(setup: PastSetup): List<String> =
    listOfNotNull(setup.grip, t("One side").takeIf { setup.oneSide }, t("Hold").takeIf { setup.hold }, setup.brand)
