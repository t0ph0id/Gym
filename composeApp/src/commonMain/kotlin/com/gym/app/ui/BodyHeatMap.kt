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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.Path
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
 * sets are plain. Head, neck, knees and forearms aren't tracked, so they're always plain. The outlines are
 * from react-body-highlighter (see BodyShapes.kt).
 */
@Composable
fun BodyHeatMap(
    heat: Map<Target, Float>,
    modifier: Modifier = Modifier,
    showLabels: Boolean = true,
) {
    val blank = MaterialTheme.colorScheme.surfaceContainerHighest
    val skin = MaterialTheme.colorScheme.outlineVariant
    fun fill(m: Target): Color = heat[m]?.takeIf { it > 0f }?.let(::heatColor) ?: blank
    // The outlines have one deltoid per side, so the side delts share it with the front or rear ones.
    fun delt(m: Target): Color {
        val h = ((heat[m] ?: 0f) + (heat[Target.SideDelts] ?: 0f)) / 2f
        return if (h > 0f) heatColor(h) else blank
    }
    fun colour(part: Target?): Color = when (part) {
        null -> skin
        Target.FrontDelts, Target.RearDelts -> delt(part)
        else -> fill(part)
    }
    val described = heat.entries.sortedBy { it.value }.joinToString(", ") { "${t(it.key.label)} ${(it.value * 100).toInt()}%" }
    Column(modifier.semantics { contentDescription = t("Muscle heat map: {0}", described) }, horizontalAlignment = Alignment.CenterHorizontally) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Figure(t("Front view"), showLabels) { drawShapes(FRONT_SHAPES, ::colour) }
            Figure(t("Back view"), showLabels) { drawShapes(BACK_SHAPES, ::colour) }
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

// The outlines are on a 100 × 200 grid, scaled to the canvas.
private const val W = 100f
private const val H = 200f

private fun DrawScope.drawShapes(shapes: List<BodyShape>, colour: (Target?) -> Color) {
    val k = size.width / W
    shapes.forEach { shape ->
        val p = shape.points
        val path = Path().apply {
            moveTo(p[0] * k, p[1] * k)
            var i = 2
            while (i + 1 < p.size) { lineTo(p[i] * k, p[i + 1] * k); i += 2 }
            close()
        }
        drawPath(path, colour(shape.part))
    }
}
