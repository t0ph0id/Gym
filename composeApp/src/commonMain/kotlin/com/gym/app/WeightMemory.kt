package com.gym.app

/**
 * Everything about remembered weights, kept free of Firebase so it can be unit tested:
 * which weight to pre-fill, how to re-fill when the gym/brand/type changes, what to remember when
 * a workout is finished, and the "Last time" line.
 *
 * Weights are remembered per exercise + gym + machine brand (+ one side or hold, + grip), see [weightKeys].
 */
class WeightMemory(
    private val byMember: Map<String, LastWeights>,
    private val homeGymId: String,
    private val notesByMember: Map<String, Map<String, String>> = emptyMap(),
    /** The same machine at more than one gym, see [Partnership.machineLinks]. */
    private val links: Map<String, String> = emptyMap(),
    /** Free-weight exercises share weights and bests across every gym, see [isFreeWeight]. */
    private val freeWeight: (String) -> Boolean = { isFreeWeight(it) },
) {
    /**
     * Setup keys that count as the same as [key]: a linked machine at other gyms, or for free weights
     * the same exercise version at every gym (and with any brand) that [member] has data for.
     */
    private fun sameSetups(member: String, name: String, key: String): Set<String> {
        if (!freeWeight(name)) return sameMachine(key, links)
        val m = byMember[member] ?: return setOf(key)
        return (m.weights.keys + m.last.keys + m.best.keys).filter { "@" in it && versionOf(it) == versionOf(key) }.toSet() + key
    }

    /** What a setup of [name] counts as when looking for a best, see [machineKey]. */
    private fun machineOf(name: String, setupKey: String): String = machineKey(name, setupKey, links, freeWeight)

    /** The same memory with other [links] (just changed, before they're saved and read back). */
    fun relinked(links: Map<String, String>) = WeightMemory(byMember, homeGymId, notesByMember, links, freeWeight)

    /**
     * Where this exercise version was done at gyms other than [gymId]: setup key → that last session.
     * [members] in order of preference (yours first); a gym's branded setup hides its plain one.
     */
    fun doneElsewhere(members: List<String>, name: String, gymId: String, oneSide: Boolean, grip: String?, hold: Boolean = false): Map<String, Performance> {
        val version = versionOf(weightKeys(name, gymId, null, oneSide, grip, hold).first())
        val found = linkedMapOf<String, Performance>()
        for (m in members) {
            val last = byMember[m]?.last.orEmpty()
            for ((key, perf) in last.entries.sortedByDescending { it.value.at }) {
                val parts = key.split("@")
                if (parts.size < 2 || parts[0] != version || parts[1] == gymId) continue
                if (parts.size == 2 && last.keys.any { it.startsWith("$key@") }) continue
                found.getOrPut(key) { perf }
            }
        }
        return found
    }

    /** [member]'s remembered weights as loaded (null if not loaded or never saved). */
    fun lastWeightsOf(member: String): LastWeights? = byMember[member]

    /** Where this exercise was actually done. */
    fun gymOf(workout: Workout, ex: WorkoutExercise): String = ex.gymId ?: workout.gymId ?: homeGymId

    fun weight(member: String, name: String, gymId: String, brand: String?, oneSide: Boolean, grip: String? = null, hold: Boolean = false): Double? {
        val weights = byMember[member]?.weights ?: return null
        freshest(member, name, weightKeys(name, gymId, brand, oneSide, grip, hold)) { it in weights }?.let { return weights[it] }
        // Weights saved before gyms existed were all at the home gym (and never one side, a hold or with a grip).
        return if (gymId == homeGymId && !oneSide && !hold && gripKey(grip) == null) weights[exerciseKey(name)] else null
    }

    fun weight(member: String, workout: Workout, ex: WorkoutExercise): Double? =
        weight(member, ex.name, gymOf(workout, ex), ex.brand, ex.oneSide, ex.grip, ex.hold)

    /**
     * The weights of [member]'s last session with an EMOM exercise, round by round, when they built up
     * (82.5, 82.5, 85, …); empty for other exercises, or when it was one weight throughout.
     */
    fun ramp(member: String, workout: Workout, ex: WorkoutExercise): List<Double> {
        if (ex.emomSeconds == null || ex.hold) return emptyList()
        val weights = lastTime(member, workout, ex)?.sets.orEmpty().map { it.weight ?: return emptyList() }
        return if (weights.distinct().size > 1) weights else emptyList()
    }

    /** What to fill in for [member]'s working set [index] (from 0): that round of the [ramp], else the remembered weight. */
    fun prefill(member: String, workout: Workout, ex: WorkoutExercise, index: Int): Double? =
        ramp(member, workout, ex).atRound(index) ?: weight(member, workout, ex)

    /** What [member] did last time for this exercise in the same setup, if anything. */
    fun lastTime(member: String, workout: Workout, ex: WorkoutExercise): Performance? {
        val last = byMember[member]?.last ?: return null
        return freshest(member, ex.name, weightKeys(ex.name, gymOf(workout, ex), ex.brand, ex.oneSide, ex.grip, ex.hold)) { it in last }?.let { last[it] }
    }

    /**
     * Of [keys] (most specific first) and the same machine at other gyms, the one [has] data for
     * that was used last: here unless the linked machine was used more recently.
     */
    private fun freshest(member: String, name: String, keys: List<String>, has: (String) -> Boolean): String? {
        val own = keys.firstOrNull(has)
        val linked = (sameSetups(member, name, keys.first()) - keys.toSet()).filter(has)
        if (linked.isEmpty()) return own
        val last = byMember[member]?.last.orEmpty()
        return (listOfNotNull(own) + linked).maxByOrNull { last[it]?.at ?: -1L }
    }

    /**
     * The next step up for [member], when last time in this setup every set at the top weight hit
     * the target reps (allowing one lighter warm-up set: at least targetSets - 1 of them); null
     * otherwise, or when the pre-filled weight has already gone past it.
     */
    fun suggestion(member: String, workout: Workout, ex: WorkoutExercise): Double? {
        if (ex.hold) return null // a hold goes up in time, not weight
        val last = lastTime(member, workout, ex) ?: return null
        val top = last.sets.mapNotNull { it.weight }.maxOrNull()?.takeIf { it > 0 } ?: return null
        val atTop = last.sets.filter { it.weight == top }
        if (atTop.size < maxOf(1, ex.targetSets - 1)) return null
        if (atTop.any { (it.reps ?: 0) < ex.targetReps }) return null
        val remembered = weight(member, workout, ex)
        if (remembered != null && remembered > top) return null
        return nextWeight(top)
    }

    /**
     * [member]'s machine note ("seat 4") for this exercise in this setup: the brand-specific note if
     * there is one, else the gym-wide one. Notes never carry over between gyms.
     */
    fun note(member: String, workout: Workout, ex: WorkoutExercise): String? {
        val notes = notesByMember[member] ?: return null
        // Seat and pad settings belong to the machine, so they're shared by every grip.
        for (key in weightKeys(ex.name, gymOf(workout, ex), ex.brand, ex.oneSide, hold = ex.hold)) notes[key]?.let { return it }
        return null
    }

    /** Where a note for this exercise is saved: as specific as the setup allows (gym + brand). */
    fun noteKey(workout: Workout, ex: WorkoutExercise): String =
        weightKeys(ex.name, gymOf(workout, ex), ex.brand, ex.oneSide, hold = ex.hold).first()

    /** Fresh sets for each member, pre-filled with their remembered weight (an EMOM's build-up, see [ramp]) and the target reps. */
    fun newSets(
        workout: Workout,
        ex: WorkoutExercise,
        members: List<String>,
        updatedBy: String,
        now: Long,
        newId: () -> String,
    ): List<WorkoutSet> = members.flatMap { member ->
        (0 until ex.targetSets).map { i ->
            WorkoutSet(
                id = newId(), exerciseId = ex.id, uid = member, order = i, weight = prefill(member, workout, ex, i),
                reps = ex.targetReps, updatedBy = updatedBy, updatedAt = now,
            )
        }
    }

    /**
     * After a gym/brand/type change, swap in the remembered weight for the new setup on sets that
     * aren't ticked off and still hold the old pre-filled weight (typed-in numbers are kept).
     * Returns only the sets that change.
     */
    fun refill(
        before: Workout,
        after: Workout,
        sets: List<WorkoutSet>,
        updatedBy: String,
        now: Long,
        /** The memory the sets were filled from, when it differs (a machine was just linked). */
        previous: WeightMemory = this,
    ): List<WorkoutSet> =
        sets.mapNotNull { s ->
            if (s.done || s.warmUp) return@mapNotNull null
            val exBefore = before.exercises.firstOrNull { it.id == s.exerciseId } ?: return@mapNotNull null
            val exAfter = after.exercises.firstOrNull { it.id == s.exerciseId } ?: return@mapNotNull null
            val old = previous.prefill(s.uid, before, exBefore, s.order)
            val new = prefill(s.uid, after, exAfter, s.order)
            if (old == new || (s.weight != null && s.weight != old)) null
            else s.copy(weight = new, updatedBy = updatedBy, updatedAt = now)
        }

    /** Everything a finish writes: updated memory per person, progress records and new bests. */
    data class FinishResult(
        val memory: Map<String, LastWeights>,
        val progress: List<ProgressPoint>,
        val prs: Map<String, List<String>>,
    )

    /**
     * Finishing [workout]: [afterFinish]'s memory updates plus one [ProgressPoint] per person per
     * exercise with data, and personal bests (top weight above the previous best for that exact setup;
     * a first-ever session isn't counted as a best).
     */
    fun finish(workout: Workout, sets: List<WorkoutSet>, now: Long): FinishResult {
        val memory = afterFinish(workout, sets, now).toMutableMap()
        val prs = mutableMapOf<String, MutableList<String>>()
        val progress = progressPoints(workout, sets, now)
        for ((member, points) in progress.groupBy { it.uid }) {
            val newBests = mutableMapOf<String, Double>()
            for (p in points) {
                val value = p.bestOrNull() ?: continue
                // The same machine at another gym counts too.
                val best = byMember[member]?.best.orEmpty()
                val machine = machineOf(p.exercise, p.setupKey)
                val previous = best.filterKeys { "@" in it && machineOf(p.exercise, it) == machine }.values.maxOrNull()
                if (previous != null && value > previous) prs.getOrPut(member) { mutableListOf() } += p.exercise
                if (previous == null || value > previous) newBests[p.setupKey] = value
            }
            if (newBests.isNotEmpty()) {
                val base = memory[member] ?: byMember[member] ?: LastWeights()
                memory[member] = base.copy(best = base.best + newBests)
            }
        }
        return FinishResult(memory, progress, prs)
    }

    /**
     * What to store per member when [workout] is finished: the working weight (last ticked set with a
     * weight) and the ticked sets for "Last time". Un-ticked sets are ignored.
     * Only members with something new are returned; their existing memory is merged in.
     */
    fun afterFinish(workout: Workout, sets: List<WorkoutSet>, now: Long): Map<String, LastWeights> =
        sets.map { it.uid }.distinct().mapNotNull { member ->
            val weightUpdates = mutableMapOf<String, Double>()
            val lastUpdates = mutableMapOf<String, Performance>()
            for (ex in workout.exercises) {
                if (exerciseKey(ex.name).isEmpty()) continue
                // Only ticked sets count (un-ticked ones still hold pre-filled numbers nobody lifted).
                val counted = sets.filter { it.uid == member && it.exerciseId == ex.id && it.counts }.sortedBy { it.order }
                val keys = weightKeys(ex.name, gymOf(workout, ex), ex.brand, ex.oneSide, ex.grip, ex.hold)

                counted.lastOrNull { it.weight != null }?.weight?.let { w ->
                    keys.forEach { weightUpdates[it] = w }
                }

                if (counted.isNotEmpty()) {
                    val perf = Performance(counted.map { SetRecord(it.weight, it.reps) }, now)
                    keys.forEach { lastUpdates[it] = perf }
                }
            }
            if (weightUpdates.isEmpty() && lastUpdates.isEmpty()) return@mapNotNull null
            val existing = byMember[member] ?: LastWeights()
            member to existing.copy(weights = existing.weights + weightUpdates, last = existing.last + lastUpdates)
        }.toMap()

    /** What fixing a finished workout writes: memory per person, progress to save and to delete, bests. */
    data class RefinishResult(
        val memory: Map<String, LastWeights>,
        val upserts: List<ProgressPoint>,
        val deleteIds: List<String>,
        val prs: Map<String, List<String>>,
    )

    /**
     * Works out again what finishing [workout] wrote, after its sets were corrected: its progress
     * records, its personal bests (against the [allProgress] records from before it), each setup's best
     * ever, and "Last time" plus the pre-filled weight, but those only where this workout is still the
     * most recent one with that setup (fixing an old workout doesn't overwrite newer numbers).
     */
    fun refinish(workout: Workout, sets: List<WorkoutSet>, allProgress: List<ProgressPoint>): RefinishResult {
        val at = workout.finishedAt ?: return RefinishResult(emptyMap(), emptyList(), emptyList(), workout.prs)
        val points = progressPoints(workout, sets, at)
        val others = allProgress.filter { it.workoutId != workout.id }
        val old = allProgress.filter { it.workoutId == workout.id }
        val deleteIds = old.map { it.id }.filter { id -> points.none { it.id == id } }

        val prs = mutableMapOf<String, MutableList<String>>()
        for (p in points) {
            val top = p.bestOrNull() ?: continue
            // The same machine at another gym counts too, as in [finish].
            val machine = machineOf(p.exercise, p.setupKey)
            val previous = others.filter { it.uid == p.uid && it.at < at && machineOf(it.exercise, it.setupKey) == machine }.mapNotNull { it.bestOrNull() }.maxOrNull()
            if (previous != null && top > previous) prs.getOrPut(p.uid) { mutableListOf() } += p.exercise
        }

        val memory = mutableMapOf<String, LastWeights>()
        for (member in (sets.map { it.uid } + old.map { it.uid }).distinct()) {
            val existing = byMember[member] ?: LastWeights()
            var best = existing.best
            for (setupKey in (points + old).filter { it.uid == member }.map { it.setupKey }.distinct()) {
                val top = (others.filter { it.uid == member && it.setupKey == setupKey } + points.filter { it.uid == member && it.setupKey == setupKey })
                    .mapNotNull { it.bestOrNull() }.maxOrNull()
                best = if (top == null) best - setupKey else best + (setupKey to top)
            }
            val weights = existing.weights.toMutableMap()
            val last = existing.last.toMutableMap()
            // Setups this workout wrote at finish but no longer has (its grip, brand or type was changed
            // afterwards): go back to that setup's previous session, or forget it if there was none.
            // Progress records keep only the top set, so "Last time" comes back as that one set.
            val current = workout.exercises.flatMap { weightKeys(it.name, gymOf(workout, it), it.brand, it.oneSide, it.grip, it.hold) }.toSet()
            for (key in last.filterValues { it.at == at }.keys - current) {
                val before = others.filter { p -> p.uid == member && p.at < at && p.topWeight != null && key in weightKeys(p.exercise, p.gymId, p.brand, p.oneSide, p.grip, p.hold) }
                    .maxByOrNull { it.at }
                if (before != null) {
                    weights[key] = before.topWeight!!
                    last[key] = Performance(listOf(SetRecord(before.topWeight, before.topReps)), before.at)
                } else {
                    weights.remove(key)
                    last.remove(key)
                }
            }
            for (ex in workout.exercises) {
                if (exerciseKey(ex.name).isEmpty()) continue
                val counted = sets.filter { it.uid == member && it.exerciseId == ex.id && it.counts }.sortedBy { it.order }
                if (counted.isEmpty()) continue
                for (key in weightKeys(ex.name, gymOf(workout, ex), ex.brand, ex.oneSide, ex.grip, ex.hold)) {
                    val newer = (last[key]?.at ?: Long.MIN_VALUE) > at
                    if (newer) continue
                    last[key] = Performance(counted.map { SetRecord(it.weight, it.reps) }, at)
                    counted.lastOrNull { it.weight != null }?.weight?.let { weights[key] = it }
                }
            }
            val updated = existing.copy(weights = weights, last = last, best = best)
            if (updated != existing) memory[member] = updated
        }
        return RefinishResult(memory, points, deleteIds, prs)
    }

    /** One [ProgressPoint] per person per exercise with ticked sets. */
    private fun progressPoints(workout: Workout, sets: List<WorkoutSet>, at: Long): List<ProgressPoint> =
        sets.map { it.uid }.distinct().flatMap { member ->
            workout.exercises.mapNotNull { ex ->
                if (exerciseKey(ex.name).isEmpty()) return@mapNotNull null
                val counted = sets.filter { it.uid == member && it.exerciseId == ex.id && it.counts }
                if (counted.isEmpty()) return@mapNotNull null
                val gymId = gymOf(workout, ex)
                val top = topSet(counted, ex.hold)
                ProgressPoint(
                    id = "${workout.id}_${member}_${ex.id}",
                    workoutId = workout.id,
                    uid = member,
                    exercise = ex.name,
                    exerciseKey = exerciseKey(ex.name),
                    setupKey = weightKeys(ex.name, gymId, ex.brand, ex.oneSide, ex.grip, ex.hold).first(),
                    gymId = gymId,
                    brand = ex.brand,
                    oneSide = ex.oneSide,
                    hold = ex.hold,
                    grip = ex.grip,
                    at = at,
                    topWeight = top?.weight,
                    topReps = top?.reps,
                    volume = counted.sumOf { (it.weight ?: 0.0) * (it.reps ?: 0) },
                    sets = counted.size,
                )
            }
        }
}

/** A session's top set: the heaviest (then most reps), or for a [hold] the longest (then heaviest). */
internal fun topSet(sets: List<WorkoutSet>, hold: Boolean): WorkoutSet? =
    if (hold) sets.maxWithOrNull(compareBy<WorkoutSet>({ it.reps ?: -1 }, { it.weight ?: -1.0 }))
    else sets.maxWithOrNull(compareBy<WorkoutSet>({ it.weight ?: -1.0 }, { it.reps ?: -1 }))

/** "80×10 · 80×10 · 85×8" (bodyweight sets show just the reps); a [hold]'s as "20 s" or "5 kg 20 s". */
fun Performance.summary(hold: Boolean = false): String = groupRepeats(sets.map { s ->
    val kg = s.weight?.takeIf { it > 0 }
    when {
        hold && kg != null -> "${formatWeight(kg)} kg ${s.reps ?: 0} s"
        hold -> "${s.reps ?: 0} s"
        kg != null && s.reps != null -> "${formatWeight(kg)}×${s.reps}"
        kg != null -> "${formatWeight(kg)} kg"
        else -> "${s.reps ?: 0} reps"
    }
}).joinToString(" · ")

/**
 * A long list of sets (over [GROUP_OVER], e.g. an EMOM) with equal ones in a row put together:
 * "3 × (82.5 × 3)" instead of the same thing three times. Shorter lists stay as they are.
 */
fun groupRepeats(labels: List<String>): List<String> {
    if (labels.size <= GROUP_OVER) return labels
    val runs = mutableListOf<Pair<String, Int>>()
    for (l in labels) {
        val last = runs.lastOrNull()
        if (last?.first == l) runs[runs.lastIndex] = l to last.second + 1 else runs += l to 1
    }
    return runs.map { (l, n) -> if (n == 1) l else "$n × ($l)" }
}

private const val GROUP_OVER = 5

/**
 * The usual next step up from [kg]: 1 kg for light dumbbells (whole kilos under 10; 7.5 is a machine
 * or plate step, so 2.5), otherwise 2.5 kg.
 */
fun nextWeight(kg: Double): Double = kg + if (kg < 10 && kg % 1.0 == 0.0) 1.0 else 2.5

/** Round [index]'s weight of a ramp, staying at its last one after that; null without a ramp. */
fun List<Double>.atRound(index: Int): Double? = getOrNull(index) ?: lastOrNull()

/**
 * What [uid]'s remembered weights and bests are missing: a pre-fill weight for every setup with a
 * "Last time" (its last set with a weight, as finishing stores it), and each setup's best from the
 * progress records where the stored one is missing or lower. Repairs the record after a save that
 * wiped them; empty when nothing is missing.
 */
fun missingMemory(stored: LastWeights, points: List<ProgressPoint>, uid: String): LastWeights {
    val weights = stored.last.filterKeys { it !in stored.weights }
        .mapNotNull { (key, perf) -> perf.sets.lastOrNull { it.weight != null }?.weight?.let { key to it } }
        .toMap()
    val tops = points.filter { it.uid == uid && it.setupKey.isNotEmpty() }
        .mapNotNull { p -> p.bestOrNull()?.let { p.setupKey to it } }
        .groupBy({ it.first }, { it.second })
        .mapValues { (_, values) -> values.max() }
    val best = tops.filter { (key, top) -> stored.best[key].let { it == null || it < top } }
    return LastWeights(weights = weights, best = best)
}
