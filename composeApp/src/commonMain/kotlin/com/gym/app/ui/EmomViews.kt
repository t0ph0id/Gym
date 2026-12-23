package com.gym.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gym.app.WorkoutExercise
import com.gym.app.nowMillis
import com.gym.app.state.EMOM_LEAD_IN_SECONDS
import com.gym.app.state.Emom
import com.gym.app.state.formatInterval
import com.gym.app.t
import kotlinx.coroutines.delay

/* EMOM: an exercise done as one set at the start of every interval, with a round clock that buzzes. */

/** Intervals offered: 0:30 to 5:00, in 15-second steps. */
private val INTERVALS = (30..300 step 15).toList()

/** "EMOM · 10 × 2 · every 1:00" with a start button, on an exercise set up as an EMOM. */
@Composable
internal fun EmomStartRow(seconds: Int, rounds: Int, reps: Int, running: Emom?, onStart: () -> Unit, onSetUp: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Default.Timer, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.tertiary)
        Spacer(Modifier.width(6.dp))
        TextButton(onClick = onSetUp, modifier = Modifier.weight(1f)) {
            Text(
                t("EMOM · {0} × {1} · every {2}", running?.rounds ?: rounds, reps, formatInterval(running?.let { (it.intervalMs / 1000).toInt() } ?: seconds)),
                color = MaterialTheme.colorScheme.tertiary,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (running == null) {
            FilledTonalButton(onClick = onStart) {
                Icon(Icons.Default.PlayArrow, null, Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text(t("Start"))
            }
        } else {
            Text(t("Running"), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.tertiary)
        }
    }
}

/** Rounds and interval for an EMOM; [onStart] starts it now, [onSave] only keeps the settings, [onOff] turns EMOM off. */
@Composable
internal fun EmomDialog(
    exercise: WorkoutExercise,
    rounds: Int,
    reps: Int,
    onDismiss: () -> Unit,
    onOff: (() -> Unit)?,
    onSave: (rounds: Int, reps: Int, seconds: Int) -> Unit,
    onStart: (rounds: Int, reps: Int, seconds: Int) -> Unit,
) {
    var n by remember { mutableIntStateOf(reps.coerceIn(1, 50)) }
    var r by remember { mutableIntStateOf(rounds.coerceIn(1, 30)) }
    var i by remember { mutableIntStateOf(INTERVALS.indexOf(exercise.emomSeconds ?: 60).coerceAtLeast(0)) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(t("EMOM: {0}", exercise.name)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    t("One set at the start of every interval, after a 10-second lead-in. The bar at the bottom flashes as each round starts (no sound or vibration)."),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                ValueStepper(t("Rounds"), "$r", r > 1, r < 30, { r-- }, { r++ })
                ValueStepper(t("Reps"), "$n", n > 1, n < 50, { n-- }, { n++ })
                ValueStepper(t("Every"), formatInterval(INTERVALS[i]), i > 0, i < INTERVALS.lastIndex, { i-- }, { i++ })
                Text(
                    t("Your sets are set to match the rounds and reps. Tick each one as you do it."),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (onOff != null) TextButton(onClick = onOff) { Text(t("Turn EMOM off")) }
            }
        },
        confirmButton = { TextButton(onClick = { onStart(r, n, INTERVALS[i]) }) { Text(t("Start")) } },
        dismissButton = { TextButton(onClick = { onSave(r, n, INTERVALS[i]) }) { Text(t("Save")) } },
    )
}

@Composable
private fun ValueStepper(label: String, value: String, canDown: Boolean, canUp: Boolean, onDown: () -> Unit, onUp: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
        IconButton(onClick = onDown, enabled = canDown) { Icon(Icons.Default.Remove, t("Less")) }
        Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center, modifier = Modifier.widthIn(min = 44.dp))
        IconButton(onClick = onUp, enabled = canUp) { Icon(Icons.Default.Add, t("More")) }
    }
}

/** The running EMOM at the bottom of the workout: round, time left in it, a bar, and Stop. */
@Composable
internal fun EmomBar(emom: Emom, onExtend: (Int) -> Unit, onStop: () -> Unit) {
    var now by remember { mutableStateOf(nowMillis()) }
    LaunchedEffect(emom) { while (true) { now = nowMillis(); delay(200) } }
    val round = emom.round(now)
    val over = round > emom.rounds
    val left = emom.leftInRound(now)
    val secs = ((left + 999) / 1000).toInt()
    val span = if (round == 0) EMOM_LEAD_IN_SECONDS * 1000L else emom.intervalMs
    // A new round: the bar lights up for 2 s, to see from the rack with the phone propped up.
    val flash = emom.justStarted(now)
    Surface(
        color = when {
            flash -> MaterialTheme.colorScheme.primary
            over -> MaterialTheme.colorScheme.tertiaryContainer
            else -> MaterialTheme.colorScheme.surfaceContainerHighest
        },
        contentColor = if (flash) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
        tonalElevation = 3.dp,
    ) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding()) {
            LinearProgressIndicator(
                progress = { if (over) 1f else 1f - left.toFloat() / span },
                modifier = Modifier.fillMaxWidth(),
            )
            // The round has the full width, so it fits with larger text too; the clock is big, as it's
            // read from the bar, a few steps away.
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                Text(
                    when {
                        over -> t("EMOM done!")
                        round == 0 -> t("Get ready")
                        flash -> t("Go! Round {0} / {1}", round, emom.rounds)
                        else -> t("Round {0} / {1}", round, emom.rounds)
                    },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        if (over) "" else if (round == 0) "$secs" else formatInterval(secs),
                        style = MaterialTheme.typography.displaySmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        modifier = Modifier.weight(1f),
                    )
                    // Dark on the lit-up bar: the usual teal would vanish into it.
                    val colors = ButtonDefaults.textButtonColors(
                        contentColor = if (flash) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.primary,
                    )
                    if (!over) {
                        TextButton(onClick = { onExtend(1) }, colors = colors) { Text("+1") }
                        TextButton(onClick = { onExtend(5) }, colors = colors) { Text("+5") }
                    }
                    TextButton(onClick = onStop, colors = colors) { Text(if (over) t("OK") else t("Stop"), maxLines = 1) }
                }
                Text(emom.exerciseName, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
