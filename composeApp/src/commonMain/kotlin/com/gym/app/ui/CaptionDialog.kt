package com.gym.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.gym.app.captionIngredients
import kotlinx.coroutines.delay

/**
 * Opens an Instagram post ([embed]) and hands over the ingredients from its caption as soon as it
 * shows. If there's no clear list, the post stays open so you can copy from the caption yourself.
 */
@Composable
fun CaptionDialog(embed: String, onFound: (List<String>) -> Unit, onDismiss: () -> Unit) {
    var last by remember { mutableStateOf(emptyList<String>()) }
    var done by remember { mutableStateOf(false) }
    var gaveUp by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { delay(20_000); gaveUp = true }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (gaveUp) "No list found" else "Reading the caption…") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (gaveUp) Text("If the ingredients are in the caption, press and hold the text to copy them.") else LinearProgressIndicator(Modifier.fillMaxWidth())
                WebPageText(
                    embed,
                    onText = { text ->
                        val found = captionIngredients(text)
                        // The same list twice in a row: the caption has finished loading.
                        if (!done && found.isNotEmpty() && found == last) { done = true; onFound(found) }
                        last = found
                    },
                    modifier = Modifier.fillMaxWidth().height(380.dp),
                )
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(if (gaveUp) "Close" else "Cancel") } },
    )
}
