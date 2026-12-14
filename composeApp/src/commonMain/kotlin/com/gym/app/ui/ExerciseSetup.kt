package com.gym.app.ui

import com.gym.app.t
import androidx.compose.runtime.collectAsState
import com.gym.app.formatWeight
import com.gym.app.gymLevel
import com.gym.app.sameMachine
import com.gym.app.weightKeys
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Notes
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gym.app.GRIP_SUGGESTIONS
import com.gym.app.GymLocation
import com.gym.app.GymViewModel
import com.gym.app.WorkoutExercise
import com.gym.app.gripKey
import com.gym.app.isCarry
import com.gym.app.setLabel
import com.gym.app.setupParts
import com.gym.app.pastSetups
import androidx.compose.ui.semantics.contentDescription

/* An exercise's setup line and dialog (type, brand, gym) and per-person machine notes. */

/** "Wide grip · One side · gym80 · at Hotel gym", or a faint t("Setup") prompt when nothing is set. */
@Composable
internal fun SetupLine(
    oneSide: Boolean,
    hold: Boolean = false,
    brand: String?,
    otherGym: String?,
    grip: String? = null,
    /** Gyms where it's linked as the same machine ("Evo Oerlikon"). */
    sameAs: String? = null,
    onClick: () -> Unit,
) {
    val parts = listOfNotNull(grip, t("One side").takeIf { oneSide }, t("Hold").takeIf { hold }, brand, otherGym?.let { t("at {0}", it) }, sameAs?.let { t("same as {0}", it) })
    Row(
        Modifier.clip(RoundedCornerShape(6.dp)).clickable(onClick = onClick).padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            if (otherGym != null) Icons.Default.Place else Icons.Default.Tune,
            null,
            Modifier.size(14.dp),
            tint = if (parts.isEmpty()) MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
            else MaterialTheme.colorScheme.tertiary,
        )
        Spacer(Modifier.width(4.dp))
        Text(
            parts.joinToString(" · ").ifEmpty { t("Setup") },
            style = MaterialTheme.typography.labelMedium,
            color = if (parts.isEmpty()) MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f)
            else MaterialTheme.colorScheme.tertiary,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ExerciseSetupDialog(
    vm: GymViewModel,
    gyms: List<GymLocation>,
    workoutGymId: String,
    exercise: WorkoutExercise,
    onDismiss: () -> Unit,
    /** [linkTo]: a setup at another gym it's the same machine as; [unlink]: no longer linked. */
    onSave: (gymId: String?, brand: String?, oneSide: Boolean, hold: Boolean, grip: String?, linkTo: String?, unlink: Boolean) -> Unit,
) {
    var gymId by remember { mutableStateOf(exercise.gymId ?: workoutGymId) }
    var grip by remember { mutableStateOf(exercise.grip.orEmpty()) }
    var oneSide by remember { mutableStateOf(exercise.oneSide) }
    var hold by remember { mutableStateOf(exercise.hold) }
    var brand by remember { mutableStateOf(exercise.brand) }
    val brandOptions = remember(gymId, gyms) { vm.gyms.brandOptions(gymId) }

    // t("Same machine as"): where you've done it at other gyms (machines only; free weights are shared anyway).
    val memory by vm.memory.collectAsState()
    val links = vm.machineLinks()
    val key = weightKeys(exercise.name, gymId, brand, oneSide, grip.trim().ifEmpty { null }, hold).first()
    val elsewhere = if (vm.isFreeWeight(exercise.name)) emptyMap()
    else memory.doneElsewhere(listOf(vm.uid) + vm.members().filter { it != vm.uid }, exercise.name, gymId, oneSide, grip.trim().ifEmpty { null }, hold)
    val linkedNow = elsewhere.keys.firstOrNull { it in sameMachine(key, links) || gymLevel(it) in sameMachine(key, links) }
    var sameAs by remember(key) { mutableStateOf(linkedNow) }
    // How it's been done before (by either of you), to copy in one tap.
    val points by vm.progress.collectAsState()
    val past = remember(points, gymId) { pastSetups(points, exercise.name, gymId, vm.uid) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(exercise.name) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (past.isNotEmpty()) {
                    Text(t("Done before with"), style = MaterialTheme.typography.labelLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        past.forEach { s ->
                            val usable = s.brand?.let { b -> brandOptions.firstOrNull { it.equals(b, ignoreCase = true) } }
                            val current = gripKey(grip) == gripKey(s.grip) && oneSide == s.oneSide && hold == s.hold && brand == usable
                            val top = if (s.topWeight != null || s.topReps != null) setLabel(s.topWeight, s.topReps, s.hold, isCarry(exercise.name)) else null
                            val where = if (s.gymId == gymId) null else vm.gymName(s.gymId)
                            FilterChip(current, onClick = {
                                grip = s.grip.orEmpty(); oneSide = s.oneSide; hold = s.hold; brand = usable
                            }, label = { Text((setupParts(s).ifEmpty { listOf(t("No setup")) } + listOfNotNull(where, top)).joinToString(" · ")) })
                        }
                    }
                }
                Text(t("Grip or handle"), style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = if (past.isNotEmpty()) 8.dp else 0.dp))
                GripChooser(grip) { grip = it }
                Text(t("Type"), style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    // One side counts reps; a hold counts seconds held.
                    FilterChip(!oneSide && !hold, onClick = { oneSide = false; hold = false }, label = { Text(t("Normal")) })
                    FilterChip(oneSide, onClick = { oneSide = true; hold = false }, label = { Text(t("One side")) })
                    FilterChip(hold, onClick = { hold = true; oneSide = false }, label = { Text(t("Hold")) })
                }
                Text(t("Machine brand"), style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(brand == null, onClick = { brand = null }, label = { Text(t("Not set")) })
                    brandOptions.forEach { b ->
                        FilterChip(brand == b, onClick = { brand = b }, label = { Text(b) })
                    }
                }
                if (gyms.size > 1) {
                    Text(t("Done at"), style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp))
                    gyms.forEach { g ->
                        GymRadioRow(
                            g.copy(name = if (g.id == workoutGymId) t("{0} (this workout)", g.name) else g.name),
                            gymId == g.id,
                        ) { gymId = g.id }
                    }
                }
                if (elsewhere.isNotEmpty()) {
                    Text(t("Same machine as"), style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp))
                    GymRadioRow(GymLocation(id = "", name = t("Not linked")), sameAs == null) { sameAs = null }
                    elsewhere.forEach { (k, perf) ->
                        val parts = k.split("@")
                        val brandName = parts.getOrNull(2)?.let { b -> vm.gyms.brandOptions(parts[1]).firstOrNull { it.equals(b, ignoreCase = true) } ?: b }
                        val top = perf.sets.mapNotNull { it.weight }.maxOrNull()
                        val label = listOfNotNull(vm.gymName(parts[1]), brandName, top?.let { t("last {0} kg", formatWeight(it)) }).joinToString(" · ")
                        GymRadioRow(GymLocation(id = k, name = label), sameAs == k) { sameAs = k }
                    }
                }
                Text(
                    t("Weights are remembered separately for each grip, gym, brand and type, unless it's the same machine as at another gym."),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val changed = sameAs != linkedNow
                onSave(gymId, brand, oneSide, hold, grip.trim().ifEmpty { null }, sameAs.takeIf { changed }, changed && sameAs == null)
            }) { Text(t("Save")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(t("Cancel")) } },
    )
}

/** Grip chips ("Wide grip", "V-handle", …) plus a field for any other; "" = not set. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GripChooser(grip: String, exclude: String? = null, onChange: (String) -> Unit) {
    // The "Other" field keeps what's typed (even when it spells a chip's name); picking a chip clears it.
    var other by remember {
        mutableStateOf(grip.takeIf { g -> g.isNotBlank() && GRIP_SUGGESTIONS.none { it.equals(g.trim(), ignoreCase = true) } }.orEmpty())
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (exclude == null) FilterChip(grip.isBlank(), onClick = { other = ""; onChange("") }, label = { Text(t("Not set")) })
        GRIP_SUGGESTIONS.filterNot { it.equals(exclude, ignoreCase = true) }.forEach { g ->
            FilterChip(other.isBlank() && grip.trim().equals(g, ignoreCase = true), onClick = { other = ""; onChange(g) }, label = { Text(g) })
        }
    }
    OutlinedTextField(
        value = other,
        onValueChange = { other = it.take(30); onChange(other) },
        placeholder = { Text(t("Other, e.g. Close-grip bar")) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        modifier = Modifier.fillMaxWidth(),
    )
}

/** t("Add another grip"): picks the grip for a second round of [exercise] (anything but its current one). */
@Composable
internal fun AnotherGripDialog(name: String, currentGrip: String?, onDismiss: () -> Unit, onAdd: (String) -> Unit) {
    var grip by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(t("Add another grip")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    t("Adds {0} again below, with its own weights.", name) +
                        if (currentGrip == null) " " + t("Set this one's grip from its setup line too.") else "",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                GripChooser(grip, exclude = currentGrip ?: "") { grip = it }
            }
        },
        confirmButton = { TextButton(onClick = { onAdd(grip) }, enabled = grip.isNotBlank()) { Text(t("Add")) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(t("Cancel")) } },
    )
}

/** One line under a person's name: their saved machine settings, or a faint t("Add note"). */
@Composable
internal fun NoteLine(note: String?, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)).clickable(onClick = onClick).padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            Icons.AutoMirrored.Filled.Notes,
            contentDescription = null,
            modifier = Modifier.size(14.dp),
            tint = if (note != null) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
        )
        Spacer(Modifier.width(4.dp))
        Text(
            note ?: t("Add note"),
            style = MaterialTheme.typography.labelSmall,
            color = if (note != null) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun NoteDialog(title: String, subtitle: String, initial: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var text by remember { mutableStateOf(TextFieldValue(initial, TextRange(initial.length))) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Text(title)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it.copy(text = it.text.take(120)) },
                    placeholder = { Text(t("e.g. seat 4, back pad 2, handles middle")) },
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    modifier = Modifier.fillMaxWidth().focusRequester(focus),
                )
                Text(
                    t("Saved for this machine at this gym, and shown every time."),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = { TextButton(onClick = { onSave(text.text) }) { Text(t("Save")) } },
        dismissButton = {
            Row {
                if (initial.isNotEmpty()) TextButton(onClick = { onSave("") }) { Text(t("Clear")) }
                TextButton(onClick = onDismiss) { Text(t("Cancel")) }
            }
        },
    )
}
