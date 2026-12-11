package com.gym.app.ui

import com.gym.app.t
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * t("Same machine"): tick the setups (gym · brand) that are the identical machine, so their progress,
 * bests and last weights count as one. [options] are setup keys with their labels; [linked] the
 * ones linked now. Fewer than two ticked unlinks them.
 */
@Composable
fun SameMachineDialog(
    exercise: String,
    options: List<Pair<String, String>>,
    linked: Set<String>,
    onSave: (Set<String>) -> Unit,
    onDismiss: () -> Unit,
) {
    var checked by remember { mutableStateOf(linked) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(t("Same machine")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    t("Tick where {0} is on the identical machine. Their progress, bests and last weights are then shared.", exercise),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                options.forEach { (key, label) ->
                    fun toggle() { checked = if (key in checked) checked - key else checked + key }
                    Row(Modifier.fillMaxWidth().clickable { toggle() }, verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(key in checked, onCheckedChange = { toggle() })
                        Text(label)
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = { onSave(checked); onDismiss() }, enabled = checked != linked) {
                Text(if (checked.size < 2 && linked.size >= 2) t("Unlink") else t("Save"))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(t("Cancel")) } },
    )
}
