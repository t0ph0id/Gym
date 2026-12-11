package com.gym.app.ui

import com.gym.app.t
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
 * go back and type it in, or tick it anyway. [hold]: reps are seconds.
 */
@Composable
fun MissingSetDialog(
    set: WorkoutSet,
    missing: MissingSetValues,
    hold: Boolean,
    onUse: () -> Unit,
    onTickAnyway: () -> Unit,
    onDismiss: () -> Unit,
) {
    val repsWord = if (hold) t("seconds") else t("reps")
    val what = when {
        missing.weight && missing.reps -> t("no weight or {0}", repsWord)
        missing.weight -> t("no weight")
        else -> t("no {0}", repsWord)
    }
    val use = listOfNotNull(
        missing.useWeight?.let { "${formatWeight(it)} kg" },
        missing.useReps?.let { "$it $repsWord" },
    ).joinToString(" × ")
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(t("Set {0} has {1}", set.order + 1, what)) },
        text = {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    t("It's saved with your progress, so it's worth filling in."),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (missing.from != null && use.isNotEmpty()) {
                    Button(onClick = onUse, modifier = Modifier.fillMaxWidth()) {
                        Text(t("Use {0} like set {1}", use, missing.from.order + 1))
                    }
                }
                OutlinedButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) { Text(t("Add it myself")) }
                TextButton(onClick = onTickAnyway, modifier = Modifier.fillMaxWidth()) { Text(t("Tick anyway")) }
            }
        },
        confirmButton = {},
    )
}
