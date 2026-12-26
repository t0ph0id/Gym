package com.gym.app.ui

import com.gym.app.t
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import com.gym.app.UnlikelyWeight
import com.gym.app.formatWeight

/** "2252.5 kg?": a weight far above anything before. [fixLabel] is the way back, [onKeep] says it's right. */
@Composable
fun UnlikelyWeightDialog(unlikely: UnlikelyWeight, fixLabel: String, onFix: () -> Unit, onKeep: () -> Unit) {
    AlertDialog(
        onDismissRequest = onFix,
        title = { Text(t("{0} kg?", formatWeight(unlikely.weight))) },
        text = {
            Text(
                unlikely.most?.let { t("That's a big jump. The most so far is {0} kg.", formatWeight(it)) } ?: t("That's very heavy. Is it right?"),
                style = MaterialTheme.typography.bodyLarge,
            )
        },
        confirmButton = { Button(onClick = onFix) { Text(fixLabel) } },
        dismissButton = { TextButton(onClick = onKeep) { Text(t("It's right")) } },
    )
}
