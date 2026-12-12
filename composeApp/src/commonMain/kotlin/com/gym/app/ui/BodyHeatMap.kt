package com.gym.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.gym.app.MuscleLoad
import com.gym.app.Target
import com.gym.app.t
import androidx.compose.foundation.background

/** How warm each part is (quads, lats, side delts…): its sets over the best trained part's, 0 for none. */
fun heatOf(loads: List<MuscleLoad>): Map<Target, Float> {
    val parts = loads.flatMap { it.targets }
    val max = parts.maxOfOrNull { it.sets }?.takeIf { it > 0 } ?: return emptyMap()
    return parts.associate { it.target to (it.sets / max).toFloat() }
}

private val COOL = Color(0xFFFFE9A8)
private val WARM = Color(0xFFFF9A3C)
private val HOT = Color(0xFFD7263D)

/** Pale yellow for a little, through orange, to red for the most trained. */
fun heatColor(heat: Float): Color =
    if (heat < 0.5f) lerp(COOL, WARM, heat / 0.5f) else lerp(WARM, HOT, (heat - 0.5f) / 0.5f)

/**
 * The body from the front and the back, each part coloured by [heat] (see [heatColor]); parts with no
 * sets are plain. Forearms, hands, knees and feet aren't tracked, so they're always plain.
 */
@Composable
fun BodyHeatMap(heat: Map<Target, Float>, modifier: Modifier = Modifier, showLabels: Boolean = true) {
    val blank = MaterialTheme.colorScheme.surfaceContainerHighest
    val skin = MaterialTheme.colorScheme.outlineVariant
    fun fill(m: Target): Color = heat[m]?.takeIf { it > 0f }?.let(::heatColor) ?: blank
    val described = heat.entries.sortedBy { it.value }.joinToString(", ") { "${t(it.key.label)} ${(it.value * 100).toInt()}%" }
    Column(modifier.semantics { contentDescription = t("Muscle heat map: {0}", described) }, horizontalAlignment = Alignment.CenterHorizontally) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Figure(t("Front view"), showLabels) { drawFront(::fill, skin) }
            Figure(t("Back view"), showLabels) { drawBack(::fill, skin) }
        }
    }
}

@Composable
private fun Figure(label: String, showLabel: Boolean, draw: DrawScope.() -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Canvas(Modifier.height(if (showLabel) 190.dp else 128.dp).aspectRatio(W / H)) {
            draw()
        }
        if (showLabel) Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** The less → more colour scale. */
@Composable
fun HeatLegend(modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(t("fewer sets"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Box(
            Modifier.width(80.dp).height(8.dp).clip(RoundedCornerShape(4.dp))
                .background(Brush.horizontalGradient(listOf(COOL, WARM, HOT))),
        )
        Text(t("more"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

// Drawn on a 100 × 220 grid, scaled to the canvas.
private const val W = 100f
private const val H = 220f

private fun DrawScope.box(color: Color, l: Float, t: Float, r: Float, b: Float, radius: Float = 5f) {
    val s = size.width / W
    drawRoundRect(color, Offset(l * s, t * s), Size((r - l) * s, (b - t) * s), CornerRadius(radius * s))
}

private fun DrawScope.oval(color: Color, cx: Float, cy: Float, rx: Float, ry: Float) {
    val s = size.width / W
    drawOval(color, Offset((cx - rx) * s, (cy - ry) * s), Size(rx * 2 * s, ry * 2 * s))
}

private fun DrawScope.poly(color: Color, vararg xy: Float) {
    val s = size.width / W
    val p = Path().apply {
        moveTo(xy[0] * s, xy[1] * s)
        var i = 2
        while (i < xy.size) { lineTo(xy[i] * s, xy[i + 1] * s); i += 2 }
        close()
    }
    drawPath(p, color)
}

/** Head, neck, forearms, hands, knees and feet: the same front and back, never coloured. */
private fun DrawScope.frame(skin: Color) {
    oval(skin, 50f, 13f, 10f, 12f)              // head
    box(skin, 44f, 22f, 56f, 31f, 3f)          // neck
    box(skin, 13f, 74f, 22f, 104f)             // forearms
    box(skin, 78f, 74f, 87f, 104f)
    oval(skin, 17f, 109f, 5f, 6f)              // hands
    oval(skin, 83f, 109f, 5f, 6f)
    box(skin, 38f, 142f, 48f, 150f, 3f)        // knees
    box(skin, 52f, 142f, 62f, 150f, 3f)
    box(skin, 37f, 199f, 48f, 206f, 3f)        // feet
    box(skin, 52f, 199f, 63f, 206f, 3f)
}

private fun DrawScope.drawFront(fill: (Target) -> Color, skin: Color) {
    frame(skin)
    oval(fill(Target.SideDelts), 25f, 39f, 7f, 8f)              // side delts, the outer cap
    oval(fill(Target.SideDelts), 75f, 39f, 7f, 8f)
    oval(fill(Target.FrontDelts), 31f, 37f, 6f, 7.5f)           // front delts
    oval(fill(Target.FrontDelts), 69f, 37f, 6f, 7.5f)
    box(fill(Target.Chest), 36f, 31f, 49.2f, 51f, 6f)           // pecs
    box(fill(Target.Chest), 50.8f, 31f, 64f, 51f, 6f)
    box(fill(Target.Biceps), 17f, 48f, 27f, 72f)                // biceps
    box(fill(Target.Biceps), 73f, 48f, 83f, 72f)
    box(fill(Target.Core), 38f, 53f, 62f, 92f, 6f)              // abs
    poly(fill(Target.Quads), 35f, 94f, 46f, 99f, 46f, 140f, 38f, 140f)       // quads
    poly(fill(Target.Quads), 65f, 94f, 54f, 99f, 54f, 140f, 62f, 140f)
    poly(fill(Target.Adductors), 47f, 100f, 49.2f, 100f, 49.2f, 124f, 47f, 130f)  // inner thigh
    poly(fill(Target.Adductors), 53f, 100f, 50.8f, 100f, 50.8f, 124f, 53f, 130f)
    oval(fill(Target.Calves), 41f, 170f, 3.5f, 15f)             // calves, seen from the front
    oval(fill(Target.Calves), 59f, 170f, 3.5f, 15f)
    box(skin, 43f, 152f, 47f, 197f, 2f)                         // shins (not tracked)
    box(skin, 53f, 152f, 57f, 197f, 2f)
}

private fun DrawScope.drawBack(fill: (Target) -> Color, skin: Color) {
    frame(skin)
    poly(fill(Target.UpperBack), 40f, 28f, 60f, 28f, 66f, 38f, 58f, 50f, 42f, 50f, 34f, 38f)  // traps, rhomboids
    oval(fill(Target.SideDelts), 25f, 39f, 7f, 8f)              // side delts
    oval(fill(Target.SideDelts), 75f, 39f, 7f, 8f)
    oval(fill(Target.RearDelts), 31f, 37f, 6f, 7.5f)            // rear delts
    oval(fill(Target.RearDelts), 69f, 37f, 6f, 7.5f)
    poly(fill(Target.Lats), 35f, 40f, 41f, 51f, 49.2f, 52f, 49.2f, 70f, 40f, 66f)   // lats
    poly(fill(Target.Lats), 65f, 40f, 59f, 51f, 50.8f, 52f, 50.8f, 70f, 60f, 66f)
    box(fill(Target.LowerBack), 41f, 71f, 59f, 86f, 4f)         // lower back
    box(fill(Target.Triceps), 17f, 48f, 27f, 72f)               // triceps
    box(fill(Target.Triceps), 73f, 48f, 83f, 72f)
    box(fill(Target.Glutes), 36f, 88f, 49.2f, 108f, 7f)         // glutes
    box(fill(Target.Glutes), 50.8f, 88f, 64f, 108f, 7f)
    box(fill(Target.Hamstrings), 37f, 110f, 48f, 140f)          // hamstrings
    box(fill(Target.Hamstrings), 52f, 110f, 63f, 140f)
    oval(fill(Target.Calves), 43f, 168f, 5.5f, 16f)             // calves
    oval(fill(Target.Calves), 57f, 168f, 5.5f, 16f)
    box(skin, 40f, 182f, 46f, 197f, 3f)                         // ankles
    box(skin, 54f, 182f, 60f, 197f, 3f)
}
