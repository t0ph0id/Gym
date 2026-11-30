package com.gym.app

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.unit.dp
import kotlin.math.abs

/** Whether a swipe in from the left edge should go back (iPhone; Android has its own back gesture). */
expect val swipeFromEdgeGoesBack: Boolean

/**
 * Goes back when a finger starts at the left edge and drags right, like iPhone apps. It only watches
 * (nothing is taken from the screens underneath) until the swipe is long enough, so lists still
 * scroll and fields still take taps, and a mostly vertical drag is left alone.
 */
fun Modifier.edgeSwipeBack(enabled: Boolean, onBack: () -> Unit): Modifier = composed {
    val isEnabled by rememberUpdatedState(enabled)
    val back by rememberUpdatedState(onBack)
    pointerInput(Unit) {
        val edge = 24.dp.toPx()
        val needed = 80.dp.toPx()
        val vertical = 24.dp.toPx()
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            if (!isEnabled || down.position.x > edge) return@awaitEachGesture
            var dx = 0f
            var dy = 0f
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                if (!change.pressed) break
                val d = change.positionChange()
                dx += d.x
                dy += d.y
                if (abs(dy) > vertical && abs(dy) > abs(dx)) break
                if (dx > needed) {
                    change.consume()
                    back()
                    break
                }
            }
        }
    }
}
