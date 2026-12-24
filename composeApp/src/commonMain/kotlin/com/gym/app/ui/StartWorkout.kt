package com.gym.app.ui

import com.gym.app.t
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gym.app.GymLocation
import com.gym.app.ProgressPoint
import com.gym.app.GymViewModel
import com.gym.app.Plan
import com.gym.app.Workout
import com.gym.app.TrainingDay

/** What the start dialog is asking about: who's training ([solo]) and where, chosen to begin with. */
internal class StartRequest(val name: String, val gymId: String, val solo: Boolean, val go: (gymId: String, solo: Boolean) -> Unit)

/**
 * Starting a workout: one dialog asks who's training (once you're paired) and where (with more than
 * one gym), with your last choice and the likely gym already picked. With neither to ask, it starts
 * straight away. Put [Dialogs] somewhere in the screen.
 */
class WorkoutStarter(private val vm: GymViewModel) {
    private var asking by mutableStateOf<StartRequest?>(null)

    private fun ask(name: String, gymId: String, solo: Boolean = vm.trainedSoloLast(), go: (gymId: String, solo: Boolean) -> Unit) {
        if (vm.hasPartner() || vm.gyms.list.value.size > 1) asking = StartRequest(name, gymId, solo, go) else go(gymId, false)
    }

    fun start(plan: Plan?) = ask(plan?.name ?: t("Empty workout"), vm.homeGymId()) { gymId, solo -> vm.startWorkout(plan, gymId, solo) }

    /** A suggested plan, not saved to Plans; [solo] as it was worked out. */
    fun startSuggested(plan: Plan, points: List<ProgressPoint>, solo: Boolean) =
        ask(plan.name, vm.homeGymId(), solo) { gymId, alone -> vm.startSuggested(plan, points, gymId, alone) }

    /**
     * One of your days: it starts from the last time you did that day at the chosen gym (the
     * exercises and machines can differ per gym), or anywhere if never there.
     */
    fun startDay(day: TrainingDay) = ask(day.name, day.last.gymId ?: vm.homeGymId()) { gymId, solo ->
        vm.repeatWorkout(day.sourceFor(gymId), gymId, solo)
    }

    fun repeat(w: Workout) = ask(w.name, w.gymId ?: vm.homeGymId()) { gymId, solo -> vm.repeatWorkout(w, gymId, solo) }

    @Composable
    fun Dialogs() {
        val gyms by vm.gyms.list.collectAsState()
        asking?.let { StartDialog(vm, gyms, it) { asking = null } }
    }
}

@Composable
private fun StartDialog(vm: GymViewModel, gyms: List<GymLocation>, request: StartRequest, onDismiss: () -> Unit) {
    var solo by remember(request) { mutableStateOf(request.solo) }
    var gymId by remember(request) { mutableStateOf(request.gymId) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(request.name, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (vm.hasPartner()) {
                    val partner = vm.nameOf(vm.members()[1])
                    Text(t("Who's training?"), style = MaterialTheme.typography.titleSmall)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(solo, onClick = { solo = true }, label = { Text(t("Just me")) }, leadingIcon = { Icon(Icons.Default.Person, null, Modifier.size(18.dp)) })
                        FilterChip(!solo, onClick = { solo = false }, label = { Text(t("Both of us")) }, leadingIcon = { Icon(Icons.Default.Group, null, Modifier.size(18.dp)) })
                    }
                    if (solo) Text(
                        t("Just me adds only your sets. {0} can still join later from the home screen.", partner),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (gyms.size > 1) {
                    Text(t("Where are you training?"), style = MaterialTheme.typography.titleSmall)
                    gyms.forEach { g -> GymRadioRow(g, gymId == g.id) { gymId = g.id } }
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                onDismiss()
                if (!solo && vm.hasPartner()) vm.sixtyNine = true
                request.go(gymId, solo && vm.hasPartner())
            }) { Text(t("Start")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(t("Cancel")) } },
    )
}

@Composable
fun rememberWorkoutStarter(vm: GymViewModel): WorkoutStarter = remember(vm) { WorkoutStarter(vm) }
