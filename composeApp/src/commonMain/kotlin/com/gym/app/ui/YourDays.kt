package com.gym.app.ui

import com.gym.app.t
import androidx.compose.ui.draw.alpha
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import com.gym.app.GymViewModel
import com.gym.app.RankedDay
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gym.app.TrainingDay
import com.gym.app.daysAgoLabel
import com.gym.app.mainDays
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.gym.app.exerciseLabel

/**
 * Quick start with history: your usual days ("Back & Biceps · 9 days ago"), the one done longest
 * ago first, each starting with what you did last time; or an empty workout.
 */
@Composable
fun YourDaysDialog(vm: GymViewModel, days: List<TrainingDay>, onDay: (TrainingDay) -> Unit, onEmpty: () -> Unit, onDismiss: () -> Unit) {
    val points by vm.progress.collectAsState()
    val ranked = remember(days, points) { vm.rankedDays(days, points) }
    val main = remember(ranked) { mainDays(ranked) }
    var all by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(t("Quick start")) },
        text = {
            Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    t("Least trained and rested first. Pick your gym and it loads what you did there last time."),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                (if (all) ranked else main).forEach { r -> key(r.day.name) { DayRow(r) { onDay(r.day) } } }
                if (!all && ranked.size > main.size) {
                    TextButton(onClick = { all = true }, modifier = Modifier.fillMaxWidth()) { Text(t("Show {0} more", ranked.size - main.size)) }
                }
            }
        },
        // In the dialog's buttons, so it shows however long the list is.
        confirmButton = {
            TextButton(onClick = onEmpty) {
                Icon(Icons.Default.Add, null, Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text(t("Empty workout"))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(t("Cancel")) } },
    )
}

@Composable
private fun DayRow(ranked: RankedDay, onClick: () -> Unit) {
    val day = ranked.day
    // Resting days stay tappable but faded, as in Muscle balance.
    OutlinedCard(onClick = onClick, colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surface), modifier = Modifier.alpha(if (ranked.resting.isEmpty()) 1f else 0.6f)) {
        Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 10.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(day.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        daysAgoLabel(day.daysAgo),
                        style = MaterialTheme.typography.labelMedium,
                        color = if (day.daysAgo >= 7) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
                        fontWeight = if (day.daysAgo >= 7) FontWeight.SemiBold else FontWeight.Normal,
                        maxLines = 1,
                    )
                }
                ranked.reason?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = if (ranked.resting.isEmpty()) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    day.last.exercises.joinToString(", ") { exerciseLabel(it.name, it.oneSide, it.grip, it.hold) },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(Icons.Default.PlayArrow, t("Start {0}", day.name), tint = MaterialTheme.colorScheme.primary)
        }
    }
}
