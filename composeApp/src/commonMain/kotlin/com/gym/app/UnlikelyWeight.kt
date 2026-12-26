package com.gym.app

/** Heavier than this with nothing to compare it with is worth a second look. */
private const val HEAVY_WITHOUT_HISTORY = 400.0

/** A weight that looks like a typing slip. [most]: the heaviest so far, null when there's no history. */
data class UnlikelyWeight(val weight: Double, val most: Double?)

/**
 * Whether [weight] looks mistyped (2252.5 for 22.5): over one and a half times [most], and more than
 * 20 kg above it, so ordinary jumps on light exercises don't ask.
 */
fun unlikelyWeight(weight: Double?, most: Double?): UnlikelyWeight? {
    if (weight == null) return null
    val unlikely = if (most == null) weight > HEAVY_WITHOUT_HISTORY else weight > most * 1.5 && weight > most + 20
    return if (unlikely) UnlikelyWeight(weight, most) else null
}

/**
 * The heaviest [member] has done of [name]: in any setup (every gym, brand, grip and type), and in their
 * other ticked sets today ([theirSets] without [set]). Null when there's nothing.
 */
fun WeightMemory.mostSoFar(member: String, name: String, set: WorkoutSet, theirSets: List<WorkoutSet>): Double? {
    val key = exerciseKey(name)
    val m = lastWeightsOf(member)
    val before = listOfNotNull(m?.best, m?.weights).flatMap { it.entries }
        .filter { versionOf(it.key).substringBefore("~") == key }.map { it.value }
    val today = theirSets.filter { it.id != set.id && it.done }.mapNotNull { it.weight }
    return (before + today).maxOrNull()
}
