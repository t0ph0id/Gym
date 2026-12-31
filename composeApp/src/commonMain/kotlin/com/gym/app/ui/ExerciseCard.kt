package com.gym.app.ui

import com.gym.app.t
import com.gym.app.Equipment
import com.gym.app.UnlikelyWeight
import com.gym.app.missingOnTick
import com.gym.app.mostSoFar
import com.gym.app.unlikelyWeight
import com.gym.app.MissingSetValues
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.UnfoldLess
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import com.gym.app.GymViewModel
import com.gym.app.state.carryWeight
import com.gym.app.setLabel
import com.gym.app.isCarry
import com.gym.app.exerciseKey
import com.gym.app.WeightMemory
import com.gym.app.Workout
import com.gym.app.WorkoutExercise
import com.gym.app.WorkoutSet
import com.gym.app.setNumber
import com.gym.app.exerciseLabel
import com.gym.app.formatWeight
import com.gym.app.nowMillis
import com.gym.app.positionOf
import com.gym.app.summary
import com.gym.app.groupRepeats
import kotlinx.coroutines.delay

/* One exercise in a workout: both people's sets, its menu and dialogs, and the collapsed form. */

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ExerciseCard(
    vm: GymViewModel,
    workout: Workout,
    exercise: WorkoutExercise,
    sets: List<WorkoutSet>,
    members: List<String>,
    memory: WeightMemory,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onAllDone: () -> Unit,
    /** In a circuit: whether it's joined to the next exercise, and whether it's the circuit's last. */
    inCircuit: Boolean = false,
    joinedWithNext: Boolean = false,
    lastInCircuit: Boolean = true,
    /** You ticked this working set (in a circuit, to go on to its next exercise). */
    onTicked: (WorkoutSet) -> Unit = {},
) {
    var cardMenu by remember { mutableStateOf(false) }
    var editingNoteFor by remember { mutableStateOf<String?>(null) }
    val active = workout.finishedAt == null
    val catalogEntry = findExercise(exercise.name)
    // A set being ticked that has no weight or reps: (as it was, as ticked, what's missing).
    // A weight that looks mistyped, waiting for "is that right?"; and the ones already said to be right.
    var doubted by remember { mutableStateOf<DoubtedWeight?>(null) }
    var retype by remember { mutableStateOf<Pair<String, Int>?>(null) }
    var trusted by remember { mutableStateOf(emptySet<Pair<String, Double?>>()) }
    var unfilled by remember { mutableStateOf<Triple<WorkoutSet, WorkoutSet, MissingSetValues>?>(null) }
    var showDetails by remember { mutableStateOf(false) }
    var editingSetup by remember { mutableStateOf(false) }
    var addingGrip by remember { mutableStateOf(false) }
    var settingEmom by remember { mutableStateOf(false) }
    var swapping by remember { mutableStateOf(false) }
    val emomRunning by vm.emom.running.collectAsState()
    val gyms by vm.gyms.list.collectAsState()

    // U2: once every set is ticked, a running workout shows the exercise as one line (tap to open).
    val allDone = sets.isNotEmpty() && sets.all { it.done }
    var expanded by rememberSaveable(exercise.id) { mutableStateOf(false) }
    var wasDone by remember { mutableStateOf(allDone) }
    LaunchedEffect(allDone) {
        if (allDone && !wasDone) {
            expanded = false
            // Only scroll on for your own tick, not when your partner finishes theirs.
            if (sets.maxByOrNull { it.updatedAt }?.updatedBy == vm.uid) onAllDone()
        }
        wasDone = allDone
    }
    if (active && allDone && !expanded) {
        CollapsedExerciseCard(vm, exercise, sets, members, catalogEntry) { expanded = true }
        return
    }
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Column(Modifier.fillMaxWidth().padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (hasThumbnail(catalogEntry)) {
                    ExerciseThumbnail(
                        catalogEntry,
                        44.dp,
                        onClick = catalogEntry?.let { { showDetails = true } },
                    )
                    Spacer(Modifier.width(12.dp))
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        exercise.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    SetupLine(
                        oneSide = exercise.oneSide,
                        hold = exercise.hold,
                        brand = exercise.brand,
                        otherGym = exercise.gymId?.let { vm.gymName(it) },
                        grip = exercise.grip,
                        sameAs = vm.linkedGyms(workout, exercise),
                        onClick = { editingSetup = true },
                    )
                }
                Text(
                    "${exercise.targetSets} × ${exercise.targetReps}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Box {
                    IconButton(onClick = { cardMenu = true }) { Icon(Icons.Default.MoreVert, t("Exercise options")) }
                    DropdownMenu(cardMenu, onDismissRequest = { cardMenu = false }) {
                        if (canMoveUp) DropdownMenuItem(
                            text = { Text(t("Move up")) },
                            leadingIcon = { Icon(Icons.Default.ArrowUpward, null) },
                            onClick = { cardMenu = false; vm.edits.moveExercise(workout, exercise.id, -1) },
                        )
                        if (active && allDone) DropdownMenuItem(
                            text = { Text(t("Collapse")) },
                            leadingIcon = { Icon(Icons.Default.UnfoldLess, null) },
                            onClick = { cardMenu = false; expanded = false },
                        )
                        if (canMoveDown) DropdownMenuItem(
                            text = { Text(t("Move down")) },
                            leadingIcon = { Icon(Icons.Default.ArrowDownward, null) },
                            onClick = { cardMenu = false; vm.edits.moveExercise(workout, exercise.id, +1) },
                        )
                        if (canMoveDown && !joinedWithNext) DropdownMenuItem(
                            text = { Text(t("Circuit with next")) },
                            leadingIcon = { Icon(Icons.Default.Link, null) },
                            onClick = { cardMenu = false; vm.edits.setCircuit(workout, exercise.id, join = true) },
                        )
                        if (inCircuit) DropdownMenuItem(
                            text = { Text(t("Take out of circuit")) },
                            leadingIcon = { Icon(Icons.Default.LinkOff, null) },
                            onClick = { cardMenu = false; vm.edits.setCircuit(workout, exercise.id, join = false) },
                        )
                        if (active) DropdownMenuItem(
                            text = { Text(t("EMOM timer")) },
                            leadingIcon = { Icon(Icons.Default.Timer, null) },
                            onClick = { cardMenu = false; settingEmom = true },
                        )
                        DropdownMenuItem(
                            text = { Text(t("Swap exercise")) },
                            leadingIcon = { Icon(Icons.Default.SwapHoriz, null) },
                            onClick = { cardMenu = false; swapping = true },
                        )
                        DropdownMenuItem(
                            text = { Text(t("Add another grip")) },
                            leadingIcon = { Icon(Icons.Default.Add, null) },
                            onClick = { cardMenu = false; addingGrip = true },
                        )
                        DropdownMenuItem(
                            text = { Text(t("Remove exercise")) },
                            leadingIcon = { Icon(Icons.Default.Delete, null) },
                            onClick = { cardMenu = false; vm.edits.removeExercise(workout, exercise.id, sets) }, // Undo in the snackbar
                        )
                    }
                }
            }
            editingNoteFor?.let { member ->
                NoteDialog(
                    title = t("{0}'s settings", vm.nameOf(member)),
                    subtitle = listOfNotNull(
                        exercise.name,
                        exercise.brand,
                        vm.gymName(vm.gymOf(workout, exercise)),
                    ).joinToString(" · "),
                    initial = memory.note(member, workout, exercise).orEmpty(),
                    onDismiss = { editingNoteFor = null },
                    onSave = { text -> editingNoteFor = null; vm.saveNote(member, workout, exercise, text) },
                )
            }
            if (showDetails && catalogEntry != null) {
                ExerciseDetailDialog(catalogEntry, onDismiss = { showDetails = false })
            }
            if (editingSetup) {
                ExerciseSetupDialog(
                    vm = vm,
                    gyms = gyms,
                    workoutGymId = workout.gymId ?: vm.homeGymId(),
                    exercise = exercise,
                    onDismiss = { editingSetup = false },
                    onSave = { gymId, brand, oneSide, hold, grip, linkTo, unlink ->
                        editingSetup = false
                        vm.edits.changeExerciseSetup(workout, sets, exercise.id, gymId, brand, oneSide, grip, hold, linkTo, unlink)
                    },
                )
            }
            // EMOM rounds default to the most sets anyone has (at least the target), so 10 rounds means 10 sets to tick.
            val mySets = sets.filter { it.uid == vm.uid && !it.warmUp }
            // The timer runs on one phone and sets everyone's rounds: as many as whoever has most.
            val emomRounds = maxOf(sets.filter { !it.warmUp }.groupBy { it.uid }.values.maxOfOrNull { it.size } ?: 0, exercise.targetSets)
            val emomReps = mySets.filter { !it.done }.maxByOrNull { it.order }?.reps ?: exercise.targetReps
            if (active && exercise.emomSeconds != null) {
                EmomStartRow(
                    seconds = exercise.emomSeconds,
                    rounds = emomRounds,
                    reps = emomReps,
                    running = emomRunning?.takeIf { it.exerciseId == exercise.id },
                    onStart = { vm.edits.startEmom(workout, exercise, emomRounds, emomReps, exercise.emomSeconds, sets) },
                    onSetUp = { settingEmom = true },
                )
            }
            if (settingEmom) {
                EmomDialog(
                    exercise = exercise,
                    rounds = emomRounds,
                    reps = emomReps,
                    onDismiss = { settingEmom = false },
                    onOff = if (exercise.emomSeconds != null) ({ settingEmom = false; vm.edits.setEmom(workout, exercise.id, null) }) else null,
                    onSave = { r, n, s -> settingEmom = false; vm.edits.saveEmom(workout, exercise, r, n, s, sets) },
                    onStart = { r, n, s -> settingEmom = false; vm.edits.startEmom(workout, exercise, r, n, s, sets) },
                )
            }
            if (swapping) {
                // Logged under the wrong exercise: same sets, new name.
                ExercisePicker(
                    vm = vm,
                    alreadyAdded = workout.exercises.map { exerciseKey(it.name) }.toSet(),
                    single = true,
                    onDismiss = { swapping = false },
                    onAdd = { names -> swapping = false; names.firstOrNull()?.let { vm.edits.swapExercise(workout, exercise.id, it) } },
                )
            }
            if (addingGrip) {
                AnotherGripDialog(exercise.name, exercise.grip, onDismiss = { addingGrip = false }) { grip ->
                    addingGrip = false
                    vm.edits.addGripVariant(workout, exercise, grip)
                }
            }
            Spacer(Modifier.height(10.dp))
            val showLastTime = active && members.any { memory.lastTime(it, workout, exercise) != null }
            // Hit every rep last time: offer the next weight up, for the sets still on last time's weight.
            val tryNext = if (!active) emptyMap() else members.associateWith { member ->
                val next = memory.suggestion(member, workout, exercise) ?: return@associateWith null
                val top = memory.lastTime(member, workout, exercise)?.sets?.mapNotNull { it.weight }?.maxOrNull()
                val open = sets.filter { it.uid == member && !it.done && !it.warmUp && (it.weight == null || it.weight == top) }
                if (open.isEmpty()) null else next to open
            }
            val showTryNext = tryNext.values.any { it != null }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                members.forEach { member ->
                    // Colour by person (you = primary), so it stays the same on a "Just me" workout.
                    val accent = if (member == vm.uid) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.tertiary
                    val theirs = sets.filter { it.uid == member }.sortedBy { it.order }
                    // focusGroup: the keyboard's Next walks down this person's sets before the other column.
                    Column(Modifier.weight(1f).focusGroup(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        PersonLabel(vm.nameOf(member), accent)
                        // One line in every column (or none at all) so both people's set rows stay level.
                        if (showLastTime) {
                            Text(
                                t("Last:") + " " + (memory.lastTime(member, workout, exercise)?.summary(exercise.hold) ?: "–"),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (showTryNext) {
                            val hint = tryNext[member]
                            Text(
                                hint?.let { t("↑ Try {0} kg", formatWeight(it.first)) } ?: "",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = accent,
                                maxLines = 1,
                                modifier = Modifier.clip(RoundedCornerShape(6.dp))
                                    .then(
                                        if (hint == null) Modifier
                                        else Modifier.clickable {
                                            hint.second.forEach { vm.edits.updateSet(workout.id, it, it.copy(weight = hint.first)) }
                                        },
                                    )
                                    .padding(vertical = 2.dp),
                            )
                        }
                        // U5: this person's machine settings for this exercise/gym/brand.
                        if (active) {
                            NoteLine(memory.note(member, workout, exercise)) { editingNoteFor = member }
                        }
                        // In every column when anyone has sets, so both people's rows stay level.
                        val unit = repsWord(exercise.hold, exercise.name)
                        if (sets.isNotEmpty()) SetHeader(exercise.hold, unit)
                        fun save(s: WorkoutSet, updated: WorkoutSet) {
                            vm.edits.updateSet(workout.id, s, updated)
                            // U4: ticking a set off starts the rest timer on this phone.
                            // Not during an EMOM: its clock, not a rest, says when the next set starts.
                            // In a circuit, only after its last exercise (the end of a round).
                            val ticked = active && updated.done && !s.done
                            if (ticked && vm.emom.running.value == null && (lastInCircuit || updated.warmUp)) vm.rest.start()
                            // In an EMOM, ticking a heavier (or lighter) set moves that person's later sets to it
                            // (anyone's: the timer runs on one phone).
                            if (ticked && !updated.warmUp && vm.emom.running.value?.exerciseId == exercise.id) {
                                carryWeight(updated, theirs.filter { !it.warmUp }, memory.ramp(member, workout, exercise)).forEach { (b, a) -> vm.edits.updateSet(workout.id, b, a) }
                            }
                            if (ticked && !updated.warmUp && member == vm.uid) onTicked(updated)
                        }
                        fun doubt(s: WorkoutSet, weight: Double?): UnlikelyWeight? =
                            if (s.id to weight in trusted) null
                            else unlikelyWeight(weight, memory.mostSoFar(member, exercise.name, s, theirs))
                        fun tick(s: WorkoutSet, updated: WorkoutSet) {
                            // Ticked without weight or reps: ask first.
                            val missing = missingOnTick(updated, theirs, catalogEntry?.equipment == Equipment.Bodyweight)
                            if (missing != null) unfilled = Triple(s, updated, missing) else save(s, updated)
                        }
                        theirs.forEach { s ->
                            key(s.id) {
                                SetRow(
                                    s, vm.nameOf(member), accent, exercise.hold,
                                    number = setNumber(s, theirs),
                                    unit = unit,
                                    onWarmUp = { vm.edits.setWarmUp(workout.id, s, it, theirs) },
                                    onRemove = { vm.edits.removeSet(workout.id, s) },
                                    retype = retype?.takeIf { it.first == s.id }?.second ?: 0,
                                    onWeightEdited = { before, after ->
                                        // An unticked set is checked when it's ticked.
                                        if (s.done && doubted == null) doubt(s, after)?.let { u -> doubted = DoubtedWeight(s.copy(weight = after), before, u) }
                                    },
                                ) { updated ->
                                    if (updated.done && !s.done) {
                                        val unlikely = doubt(s, updated.weight)
                                        if (unlikely != null) doubted = DoubtedWeight(s, null, unlikely, ticked = updated) else tick(s, updated)
                                    } else save(s, updated)
                                }
                            }
                        }
                        doubted?.takeIf { it.set.uid == member }?.let { d ->
                            UnlikelyWeightDialog(
                                unlikely = d.unlikely,
                                fixLabel = when {
                                    d.ticked != null -> t("Change it")
                                    d.before != null -> t("Back to {0} kg", formatWeight(d.before))
                                    else -> t("Clear it")
                                },
                                onFix = {
                                    doubted = null
                                    if (d.ticked == null) vm.edits.updateSet(workout.id, d.set, d.set.copy(weight = d.before))
                                    else retype = d.set.id to (retype?.second ?: 0) + 1
                                },
                                onKeep = {
                                    doubted = null
                                    trusted = trusted + (d.set.id to d.unlikely.weight)
                                    d.ticked?.let { tick(d.set, it) }
                                },
                            )
                        }
                        unfilled?.takeIf { it.first.uid == member }?.let { (s, updated, missing) ->
                            MissingSetDialog(
                                set = updated,
                                missing = missing,
                                hold = exercise.hold,
                                onUse = {
                                    unfilled = null
                                    save(s, updated.copy(weight = updated.weight ?: missing.useWeight, reps = updated.reps ?: missing.useReps))
                                },
                                onTickAnyway = { unfilled = null; save(s, updated) },
                                onDismiss = { unfilled = null },
                            )
                        }
                        FlowRow {
                            TextButton(onClick = { vm.edits.addSet(workout, exercise, member, theirs) }) { Text(t("+ Set"), color = accent) }
                            // Each − removes the last set of its own kind; any set can go from its number's menu.
                            val lastSet = theirs.lastOrNull { !it.warmUp }
                            if (lastSet != null) {
                                // Undo in the snackbar if it had anything in it.
                                TextButton(onClick = { vm.edits.removeSet(workout.id, lastSet) }) {
                                    Text(t("− Set"), color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            TextButton(onClick = { vm.edits.addWarmUpSet(workout, exercise, member, theirs) }) {
                                Text(t("+ Warm-up"), color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            val lastWarmUp = theirs.lastOrNull { it.warmUp }
                            if (lastWarmUp != null) {
                                TextButton(onClick = { vm.edits.removeSet(workout.id, lastWarmUp) }) {
                                    Text(t("− Warm-up"), color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** "● Graciela · Leg press, set 3 · 2 min ago"; tap to jump there. Nothing if they've been idle a while. */
@Composable
internal fun PartnerPosition(name: String, workout: Workout, sets: List<WorkoutSet>, partner: String, onJump: (String) -> Unit) {
    var now by remember { mutableStateOf(nowMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(20_000); now = nowMillis() } }
    val pos = positionOf(partner, workout, sets, maxOf(now, nowMillis())) ?: return
    val minutes = ((now - pos.at) / 60_000).coerceAtLeast(0)
    val accent = MaterialTheme.colorScheme.tertiary
    Row(
        Modifier.clip(RoundedCornerShape(6.dp)).clickable { onJump(pos.exerciseId) }.padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(8.dp).background(accent, CircleShape))
        Spacer(Modifier.width(6.dp))
        Text(
            (if (pos.setNumber == 0) t("{0} · {1}, warm-up", name, pos.exerciseName) else t("{0} · {1}, set {2}", name, pos.exerciseName, pos.setNumber)) + " · " + if (minutes < 1) t("just now") else t("{0} min ago", minutes),
            style = MaterialTheme.typography.labelMedium,
            color = accent,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** A finished exercise in a running workout: name and what each of you did, on one card line. */
@Composable
internal fun CollapsedExerciseCard(
    vm: GymViewModel,
    exercise: WorkoutExercise,
    sets: List<WorkoutSet>,
    members: List<String>,
    catalogEntry: com.gym.app.CatalogExercise?,
    onExpand: () -> Unit,
) {
    Card(
        onClick = onExpand,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.6f)),
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (hasThumbnail(catalogEntry)) {
                var details by remember { mutableStateOf(false) }
                if (details && catalogEntry != null) ExerciseDetailDialog(catalogEntry, onDismiss = { details = false })
                ExerciseThumbnail(catalogEntry, 32.dp, onClick = { details = true })
                Spacer(Modifier.width(12.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(exerciseLabel(exercise.name, exercise.oneSide, exercise.grip, exercise.hold), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    members.mapNotNull { m ->
                        val theirs = sets.filter { it.uid == m && !it.warmUp }
                        if (theirs.isEmpty()) return@mapNotNull null
                        val top = theirs.mapNotNull { it.weight }.maxOrNull()
                        vm.nameOf(m) + " " + setsLabel(theirs.size) + (top?.let { " · ${formatWeight(it)} kg" } ?: "")
                    }.joinToString("   "),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(8.dp))
            Box(Modifier.size(28.dp).background(MaterialTheme.colorScheme.primary, CircleShape), contentAlignment = Alignment.Center) {
                Icon(Icons.Default.Check, t("All sets done, tap to open"), tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(18.dp))
            }
        }
    }
}

/**
 * An exercise in a finished workout, read-only: name and setup, then each person's sets as
 * "20 × 12" (ticked sets; skipped ones are left out). Tapping it switches the workout to editing.
 */
@Composable
internal fun FinishedExerciseCard(
    vm: GymViewModel,
    exercise: WorkoutExercise,
    sets: List<WorkoutSet>,
    members: List<String>,
    onEdit: () -> Unit,
) {
    val catalogEntry = findExercise(exercise.name)
    Card(onClick = onEdit, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Row(Modifier.fillMaxWidth().padding(12.dp)) {
            if (hasThumbnail(catalogEntry)) {
                var details by remember { mutableStateOf(false) }
                if (details && catalogEntry != null) ExerciseDetailDialog(catalogEntry, onDismiss = { details = false })
                ExerciseThumbnail(catalogEntry, 36.dp, onClick = { details = true })
                Spacer(Modifier.width(12.dp))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    exerciseLabel(exercise.name, exercise.oneSide, exercise.grip, exercise.hold),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                exercise.brand?.let {
                    Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                members.forEach { m ->
                    val ticked = sets.filter { it.uid == m && it.done }.sortedBy { it.order }
                    val warmUps = ticked.filter { it.warmUp }
                    val done = ticked.filter { !it.warmUp }
                    if (ticked.isEmpty() && sets.none { it.uid == m }) return@forEach
                    val accent = if (m == vm.uid) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.tertiary
                    Text(
                        buildAnnotatedString {
                            withStyle(SpanStyle(color = accent, fontWeight = FontWeight.SemiBold)) { append(vm.nameOf(m)) }
                            append("  ")
                            // Warm-ups first, faded: "warm-up 40 × 10 · 50 × 10, then 70 × 2 · ..."
                            if (warmUps.isNotEmpty()) {
                                withStyle(SpanStyle(color = MaterialTheme.colorScheme.onSurfaceVariant)) {
                                    append(t("warm-up") + " ")
                                    append(warmUps.joinToString(" · ") { s -> setLabel(s.weight, s.reps, exercise.hold, isCarry(exercise.name)).replace(" ", "\u00A0") })
                                    if (done.isNotEmpty()) append(", ")
                                }
                            }
                            if (done.isNotEmpty() || warmUps.isEmpty()) append(
                                if (done.isEmpty()) t("no sets")
                                // No-break spaces keep "40 × 12" together when the line wraps.
                                else groupRepeats(done.map { s -> setLabel(s.weight, s.reps, exercise.hold, isCarry(exercise.name)) }).joinToString(" · ") { it.replace(" ", "\u00A0") },
                            )
                        },
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        }
    }
}

/**
 * A set whose weight looks mistyped. [ticked]: the set as it would be ticked, still to be saved; null when an
 * already ticked set was edited, and then [before] is the weight to go back to.
 */
private data class DoubtedWeight(val set: WorkoutSet, val before: Double?, val unlikely: UnlikelyWeight, val ticked: WorkoutSet? = null)
