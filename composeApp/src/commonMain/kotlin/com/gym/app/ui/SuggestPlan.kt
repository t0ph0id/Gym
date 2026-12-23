package com.gym.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.horizontalScroll
import com.gym.app.FocusGroup
import com.gym.app.GymViewModel
import com.gym.app.REST_DAYS
import com.gym.app.Screen
import com.gym.app.partnersOf
import com.gym.app.MuscleLoad
import com.gym.app.Target
import com.gym.app.planName

/**
 * "Suggest a plan": shows the muscles trained least in the last 8 weeks and a plan for them, which
 * can be saved to Plans. [hasHistory] = there are finished workouts, so an empty progress list
 * just means it's still loading.
 */
@Composable
fun SuggestPlanDialog(vm: GymViewModel, hasHistory: Boolean, onDismiss: () -> Unit) {
    val progress by vm.progress.collectAsState()
    var both by remember { mutableStateOf(false) }
    var variant by remember { mutableIntStateOf(0) }
    // Focus you picked (up to two groups, newest last); none = least trained ("Auto").
    var groups by remember { mutableStateOf(listOf<FocusGroup>()) }
    var withPartner by remember { mutableStateOf(true) }
    val chosen = groups.flatMap { it.muscles }
    val partners = partnersOf(chosen)
    val suggestion = remember(progress, both, variant, groups, withPartner) {
        vm.planSuggestion(progress, both, variant, chosen, withPartner)
    }
    val loading = hasHistory && progress.isEmpty()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Suggested plan") },
        text = {
            Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (vm.hasPartner()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = !both, onClick = { both = false; variant = 0 }, label = { Text("Just me") })
                        FilterChip(selected = both, onClick = { both = true; variant = 0 }, label = { Text("Both of us") })
                    }
                }
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = groups.isEmpty(), onClick = { groups = emptyList(); variant = 0 }, label = { Text("Auto") })
                    FocusGroup.entries.forEach { g ->
                        FilterChip(
                            selected = g in groups,
                            onClick = {
                                groups = if (g in groups) groups - g else (groups + g).takeLast(2)
                                variant = 0
                            },
                            label = { Text(g.label) },
                        )
                    }
                }
                if (partners.isNotEmpty()) {
                    FilterChip(
                        selected = withPartner,
                        onClick = { withPartner = !withPartner; variant = 0 },
                        label = { Text("With ${planName(partners)}") },
                    )
                }
                when {
                    loading -> Text("Looking at your workouts…")
                    suggestion == null -> Text(
                        "Finish a few workouts first. Suggestions come from the sets you've logged.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    else -> {
                        suggestion.justTrained.forEach { (m, days) ->
                            Text(
                                "You trained ${m.label} " + when (days) { 0 -> "today"; 1 -> "1 day ago"; else -> "$days days ago" } + ".",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                        // The 8-week breakdown is how Auto picks; with your own pick only those muscles' lines show.
                        if (groups.isEmpty()) Text(
                            "Least trained in the last ${suggestion.days / 7} weeks " +
                                "(${suggestion.workouts} workout${if (suggestion.workouts == 1) "" else "s"}):",
                            style = MaterialTheme.typography.bodyMedium,
                        ) else Text("Last ${suggestion.days / 7} weeks:", style = MaterialTheme.typography.bodyMedium)
                        if (both) Text(
                            "Each muscle counts whoever of you trained it least.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        suggestion.loads.filter { groups.isEmpty() || it.muscle in suggestion.focus }.forEach {
                            LoadRow(it, it.muscle in suggestion.focus, it.muscle in suggestion.rested, suggestion.recent, if (it.even) "Both" else it.lowest?.let(vm::nameOf))
                        }
                        if (suggestion.rested.isNotEmpty()) {
                            Text(
                                "Resting ${planName(suggestion.rested)}: trained in the last $REST_DAYS days.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        TextButton(onClick = { onDismiss(); vm.navigate(Screen.MuscleBalance(both)) }) { Text("See muscle balance") }
                        HorizontalDivider()
                        Text(suggestion.plan.name, style = MaterialTheme.typography.titleMedium)
                        suggestion.plan.warmUp.takeUnless { it.isEmpty }?.let {
                            Text("Warm-up: ${it.summary()}", style = MaterialTheme.typography.bodySmall)
                        }
                        suggestion.plan.exercises.forEach { ex ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(ex.name)
                                    suggestion.targets[ex.id]?.takeIf { Target.of(it.region).size > 1 }?.let {
                                        Text(it.label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                                Text("${ex.sets} × ${ex.reps}", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        suggestion.plan.mobility.takeUnless { it.isEmpty }?.let {
                            Text("Cool-down: ${it.summary()}", style = MaterialTheme.typography.bodySmall)
                        }
                        TextButton(onClick = { variant++ }) {
                            Icon(Icons.Default.Refresh, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Other exercises")
                        }
                        Text(
                            "Saved plans can be edited like any other.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { suggestion?.let { vm.saveSuggestedPlan(it.plan) }; onDismiss() },
                enabled = suggestion != null && !loading,
            ) { Text("Save plan") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun LoadRow(load: MuscleLoad, focus: Boolean, resting: Boolean, recent: Set<Target>, who: String? = null) {
    Column(Modifier.fillMaxWidth().alpha(if (resting) 0.6f else 1f)) {
    Row(Modifier.fillMaxWidth()) {
        Text(
            load.muscle.label,
            Modifier.weight(1f),
            fontWeight = if (focus) FontWeight.Bold else FontWeight.Normal,
            color = if (focus) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
        )
        Text(
            (if (resting) "resting · " else "") + (load.lagging?.let { "${it.target.label.lowercase()} behind · " } ?: "") +
                (who?.let { "$it " } ?: "") + setsLabel(load.sets),
            fontWeight = if (focus) FontWeight.Bold else FontWeight.Normal,
            color = if (focus) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    // Legs, back and shoulders: sets per part, least trained first; just-trained parts are faded.
    if (load.targets.size > 1) {
        val faded = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
        Text(
            buildAnnotatedString {
                load.targets.forEachIndexed { i, t ->
                    if (i > 0) append(" · ")
                    if (t.target in recent && !resting) withStyle(SpanStyle(color = faded)) { append("${t.target.label} ${formatSets(t.sets)}") }
                    else append("${t.target.label} ${formatSets(t.sets)}")
                }
            },
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    }
}
