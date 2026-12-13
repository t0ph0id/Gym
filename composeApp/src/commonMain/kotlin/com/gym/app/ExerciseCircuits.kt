package com.gym.app

/*
 * Exercises done as a circuit: neighbours in a plan or workout that share a circuit id, done one set
 * of each in turn, then round again (e.g. 20 Russian twists, a suitcase carry, back to the twists).
 * Only neighbours count, so moving an exercise away takes it out of the circuit.
 */

/** The circuits in a list: index ranges of 2+ neighbours with the same non-null id. */
fun <T> circuitRuns(items: List<T>, idOf: (T) -> String?): List<IntRange> {
    val runs = mutableListOf<IntRange>()
    var start = 0
    while (start < items.size) {
        val id = idOf(items[start])
        var end = start
        while (id != null && end + 1 < items.size && idOf(items[end + 1]) == id) end++
        if (end > start) runs += start..end
        start = end + 1
    }
    return runs
}

/** The circuit [index] is in, or null when it's on its own. */
fun <T> circuitAt(items: List<T>, index: Int, idOf: (T) -> String?): IntRange? =
    circuitRuns(items, idOf).firstOrNull { index in it }

/**
 * [items] with the one at [index] done as a circuit with the next one: both (and the circuits
 * either was already in) get one id, [index]'s own, else the next one's, else [newId].
 */
fun <T> joinWithNext(items: List<T>, index: Int, newId: String, idOf: (T) -> String?, withId: (T, String?) -> T): List<T> {
    if (index !in 0 until items.lastIndex) return items
    val id = idOf(items[index]) ?: idOf(items[index + 1]) ?: newId
    val here = circuitAt(items, index, idOf) ?: index..index
    val next = circuitAt(items, index + 1, idOf) ?: (index + 1)..(index + 1)
    val joined = here.first..next.last
    return items.mapIndexed { i, it -> if (i in joined) withId(it, id) else it }
}

/**
 * [items] with the one at [index] out of its circuit. Taking out a middle one splits the circuit in
 * two (each half gets its own id), and a circuit left with one exercise is no longer one.
 */
fun <T> leaveCircuit(items: List<T>, index: Int, newId: String, idOf: (T) -> String?, withId: (T, String?) -> T): List<T> {
    val run = circuitAt(items, index, idOf) ?: return items
    val before = run.first until index
    val after = (index + 1)..run.last
    return items.mapIndexed { i, it ->
        when {
            i == index -> withId(it, null)
            i in before -> withId(it, if (before.count() > 1) idOf(it) else null)
            i in after -> withId(it, if (after.count() > 1) (if (before.count() > 1) newId else idOf(it)) else null)
            else -> it
        }
    }
}

/**
 * Where [member] is in a circuit of [exercises]: the [round] they're on (1-based; [rounds] + 1 once
 * every round is done) out of [rounds], the most sets any of its exercises has (or is meant to have).
 * A round is done when each exercise has that many ticked working sets.
 */
data class CircuitProgress(val round: Int, val rounds: Int) {
    val finished: Boolean get() = round > rounds
}

fun circuitProgress(exercises: List<WorkoutExercise>, sets: List<WorkoutSet>, member: String): CircuitProgress {
    fun working(ex: WorkoutExercise) = sets.filter { it.exerciseId == ex.id && it.uid == member && !it.warmUp }
    val rounds = exercises.maxOfOrNull { maxOf(it.targetSets, working(it).size) } ?: 0
    val done = exercises.minOfOrNull { ex -> working(ex).count { it.done } } ?: 0
    return CircuitProgress(minOf(done, rounds) + 1, rounds)
}

/**
 * After [member] ticks a working set of the exercise at [index] in [run]: the index to go to next,
 * the next exercise in the circuit, or back to its first after the last one (until every round is
 * done, then null).
 */
fun nextInCircuit(run: IntRange, index: Int, exercises: List<WorkoutExercise>, sets: List<WorkoutSet>, member: String): Int? {
    if (index !in run) return null
    if (index < run.last) return index + 1
    val progress = circuitProgress(exercises.slice(run), sets, member)
    return if (progress.finished) null else run.first
}
