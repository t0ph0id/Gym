package com.gym.app.ui

import com.gym.app.t
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gym.app.WorkoutSet
import com.gym.app.formatWeight
import com.gym.app.isCarry
import com.gym.app.parseWeight
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics

/* The weight / reps / tick row for one set, and the number box it uses. */

@Composable
internal fun PersonLabel(name: String, accent: Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).background(accent, CircleShape))
        Spacer(Modifier.width(6.dp))
        Text(name, style = MaterialTheme.typography.labelLarge, color = accent, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** "kg" and "reps" (a [hold]'s "secs") over the set boxes, lined up with [SetRow]. */
@Composable
internal fun SetHeader(hold: Boolean = false, unit: String = repsWord(hold)) {
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Spacer(Modifier.width(SET_LABEL_WIDTH))
        listOf("kg" to 1.25f, shortUnit(unit) to 1f).forEach { (label, weight) ->
            Text(
                label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.weight(weight),
            )
        }
        Spacer(Modifier.width(44.dp))
    }
}

@Composable
internal fun SetRow(
    set: WorkoutSet,
    person: String,
    accent: Color,
    hold: Boolean = false,
    /** Its number among the working sets; ignored for a warm-up, which shows "W". */
    number: Int = set.order + 1,
    unit: String = repsWord(hold),
    /** Tapping the set's number opens a menu: make it a warm-up (or working) set, or remove it. */
    onWarmUp: ((Boolean) -> Unit)? = null,
    onRemove: (() -> Unit)? = null,
    /** Left the weight box with another weight in it: what it was, and what it is now. */
    onWeightEdited: (Double?, Double?) -> Unit = { _, _ -> },
    /** Goes up when the weight should be typed again: the next digits replace it. */
    retype: Int = 0,
    onChange: (WorkoutSet) -> Unit,
) {
    // U11: TalkBack reads e.g. "Chris, set 2, weight in kilos, 80".
    val who = if (set.warmUp) t("{0}, warm-up set", person) else t("{0}, set {1}", person, number)
    val haptics = LocalHapticFeedback.current
    var menu by remember { mutableStateOf(false) }
    Row(
        Modifier.alpha(if (set.warmUp) 0.75f else 1f),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(
            Modifier.width(SET_LABEL_WIDTH).height(48.dp).clip(RoundedCornerShape(6.dp))
                .then(if (onWarmUp != null || onRemove != null) Modifier.clickable { menu = true } else Modifier),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                if (set.warmUp) "W" else "$number",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (set.warmUp) FontWeight.Bold else null,
                color = if (set.warmUp) accent else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.semantics { contentDescription = t("{0}: options", who) },
            )
            DropdownMenu(menu, onDismissRequest = { menu = false }) {
                onWarmUp?.let { f ->
                    DropdownMenuItem(
                        text = { Text(if (set.warmUp) t("Make it a working set") else t("Make it a warm-up set")) },
                        onClick = { menu = false; f(!set.warmUp) },
                    )
                }
                onRemove?.let { f ->
                    DropdownMenuItem(text = { Text(t("Remove set")) }, onClick = { menu = false; f() })
                }
            }
        }
        NumberField(
            value = formatWeight(set.weight),
            onValueChange = { onChange(set.copy(weight = parseWeight(it))) },
            placeholder = "kg",
            label = t("{0}, weight in kilos", who),
            decimal = true,
            highlight = if (set.done) accent else null,
            modifier = Modifier.weight(1.25f),
            onLeave = { before, after -> onWeightEdited(parseWeight(before), parseWeight(after)) },
            reselect = set.done to retype,
        )
        NumberField(
            value = set.reps?.toString().orEmpty(),
            onValueChange = { onChange(set.copy(reps = it.toIntOrNull())) },
            placeholder = shortUnit(unit),
            label = if (hold) t("{0}, seconds held", who) else "$who, $unit",
            decimal = false,
            highlight = if (set.done) accent else null,
            modifier = Modifier.weight(1f),
            reselect = set.done,
        )
        Box(
            Modifier.size(44.dp)
                .background(if (set.done) accent else MaterialTheme.colorScheme.surfaceContainerHighest, CircleShape)
                .focusProperties { canFocus = false }
                .clickable {
                    haptics.performHapticFeedback(if (set.done) HapticFeedbackType.ToggleOff else HapticFeedbackType.ToggleOn)
                    onChange(set.copy(done = !set.done))
                },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Default.Check,
                contentDescription = if (set.done) t("{0} done. Tap to untick", who) else t("{0}: mark done", who),
                tint = if (set.done) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                modifier = Modifier.size(22.dp),
            )
        }
    }
}

/**
 * A compact number box. It keeps its own text while focused so a live update from the other phone
 * never yanks the cursor; when not focused it shows whatever is synced.
 */
@Composable
internal fun NumberField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    label: String,
    decimal: Boolean,
    highlight: Color?,
    modifier: Modifier = Modifier,
    /** Focus left after its text changed: the text before and after. */
    onLeave: (String, String) -> Unit = { _, _ -> },
    /** When this changes (the set was ticked), the number counts as entered: the next digits replace it. */
    reselect: Any? = null,
) {
    // TextFieldValue so the whole number is selected on focus: typing replaces the pre-filled value
    // (e.g. reps "10" -> type "8") instead of appending to it.
    var field by remember { mutableStateOf(TextFieldValue(value)) }
    val text = field.text
    var focused by remember { mutableStateOf(false) }
    var textBefore by remember { mutableStateOf(value) }
    // A tap focuses the field and then places the cursor; keep the select-all from focusing instead.
    var selectAllPending by remember { mutableStateOf(false) }
    LaunchedEffect(value) { if (!focused) field = TextFieldValue(value) }
    // Ticking leaves the box focused, so a tap would only move the cursor and the next number would be
    // typed into the old one (22.5 and 25 -> 2252.5).
    LaunchedEffect(reselect) {
        if (focused) {
            field = field.copy(selection = TextRange(0, field.text.length))
            selectAllPending = true
            textBefore = field.text
        }
    }

    val color = MaterialTheme.colorScheme.onSurface
    BasicTextField(
        value = field,
        onValueChange = { new ->
            val cleaned = if (decimal) new.text.filter { it.isDigit() || it == '.' || it == ',' }.take(6)
            else new.text.filter { it.isDigit() }.take(3)
            val separators = cleaned.count { it == '.' || it == ',' }
            when {
                separators > 1 -> Unit
                cleaned == text -> {
                    // Cursor/selection moved only. Right after focusing, keep everything selected.
                    field = if (selectAllPending) {
                        selectAllPending = false
                        new.copy(text = cleaned, selection = TextRange(0, cleaned.length))
                    } else new.copy(text = cleaned)
                }
                else -> {
                    selectAllPending = false
                    field = TextFieldValue(cleaned, TextRange(cleaned.length))
                    onValueChange(cleaned)
                }
            }
        },
        singleLine = true,
        textStyle = TextStyle(color = color, textAlign = TextAlign.Center, fontWeight = FontWeight.SemiBold),
        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
        // "Next" on the keyboard hops kg -> reps -> next set's kg.
        keyboardOptions = KeyboardOptions(
            keyboardType = if (decimal) KeyboardType.Decimal else KeyboardType.Number,
            imeAction = ImeAction.Next,
        ),
        modifier = modifier.semantics { contentDescription = label }.onFocusChanged {
            if (it.isFocused && !focused) {
                field = field.copy(selection = TextRange(0, field.text.length))
                selectAllPending = true
                textBefore = field.text
            }
            if (!it.isFocused && focused && field.text != textBefore) onLeave(textBefore, field.text)
            focused = it.isFocused
        },
        decorationBox = { inner ->
            Box(
                Modifier.fillMaxWidth().height(48.dp)
                    .background(
                        highlight?.copy(alpha = 0.18f) ?: MaterialTheme.colorScheme.surfaceContainerHighest,
                        RoundedCornerShape(8.dp),
                    )
                    .padding(horizontal = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                if (text.isEmpty()) {
                    Text(placeholder, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f))
                }
                inner()
            }
        },
    )
}

/** Width of the set number ("1", "W") at the start of each set row, and the gap over it in the header. */
internal val SET_LABEL_WIDTH = 22.dp

/** [unit] as it fits over a narrow box (two people side by side): "m" for metres. Read-aloud labels keep the word. */
internal fun shortUnit(unit: String): String = if (unit == t("metres")) "m" else unit

/** What the second box counts: seconds for a hold, metres for a carry, else reps. */
internal fun repsWord(hold: Boolean, name: String = ""): String = when {
    hold -> t("secs")
    isCarry(name) -> t("metres")
    else -> t("reps")
}
