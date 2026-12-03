package com.gym.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.gym.app.MissingSetValues
import com.gym.app.WorkoutSet
import com.gym.app.formatWeight

/**
 * Ticking a set that has no weight or reps: fill it from another set and tick ("Use 4 kg like set 3"),
 * go back and type it in, or tick it anyway. [isometric]: reps are seconds.
 */
@Composable
fun MissingSetDialog(
    set: WorkoutSet,
    missing: MissingSetValues,
    isometric: Boolean,
    onUse: () -> Unit,
    onTickAnyway: () -> Unit,
    onDismiss: () -> Unit,
) {
    val repsWord = if (isometric) "seconds" else "reps"
    val what = when {
        missing.weight && missing.reps -> "no weight or $repsWord"
        missing.weight -> "no weight"
        else -> "no $repsWord"
    }
    val use = listOfNotNull(
        missing.useWeight?.let { "${formatWeight(it)} kg" },
        missing.useReps?.let { "$it $repsWord" },
    ).joinToString(" × ")
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Set ${set.order + 1} has $what") },
        text = {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "It's saved with your progress, so it's worth filling in.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (missing.from != null && use.isNotEmpty()) {
                    Button(onClick = onUse, modifier = Modifier.fillMaxWidth()) {
                        Text("Use $use like set ${missing.from.order + 1}")
                    }
                }
                OutlinedButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) { Text("Add it myself") }
                TextButton(onClick = onTickAnyway, modifier = Modifier.fillMaxWidth()) { Text("Tick anyway") }
            }
        },
        confirmButton = {},
    )
}
