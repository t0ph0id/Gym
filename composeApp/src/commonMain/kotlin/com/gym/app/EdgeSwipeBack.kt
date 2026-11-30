package com.gym.app

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.foundation.gestures.awaitFirstDown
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
 * Back handlers for the swipe, like Android's back dispatcher: the newest enabled one wins, so a
 * screen with unsaved changes can ask first (the app's own "go back a screen" is registered first).
 */
internal object SwipeBackHandlers {
    class Entry(var enabled: Boolean, var onBack: () -> Unit)

    private val entries = mutableListOf<Entry>()

    fun add(entry: Entry) { entries += entry }
    fun remove(entry: Entry) { entries -= entry }

    /** Runs the newest enabled handler; false if there was none. */
    fun back(): Boolean {
        val entry = entries.lastOrNull { it.enabled } ?: return false
        entry.onBack()
        return true
    }
}

/** Registers [onBack] for the edge swipe while this is in the composition (iPhone's PlatformBackHandler). */
@Composable
fun SwipeBackHandler(enabled: Boolean, onBack: () -> Unit) {
    val entry = remember { SwipeBackHandlers.Entry(enabled, onBack) }
    SideEffect {
        entry.enabled = enabled
        entry.onBack = onBack
    }
    DisposableEffect(entry) {
        SwipeBackHandlers.add(entry)
        onDispose { SwipeBackHandlers.remove(entry) }
    }
}

/**
 * Goes back when a finger starts at the left edge and drags right, like iPhone apps. It asks the newest
 * [SwipeBackHandler], so screens can confirm first. It only watches (nothing is taken from the
 * screens underneath) until the swipe is long enough; a drag that something on screen used (a chip
 * row scrolling sideways) or a mostly vertical one is left alone.
 */
fun Modifier.edgeSwipeBack(): Modifier = composed {
    pointerInput(Unit) {
        val edge = 24.dp.toPx()
        val needed = 80.dp.toPx()
        val vertical = 24.dp.toPx()
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            if (down.position.x > edge) return@awaitEachGesture
            var dx = 0f
            var dy = 0f
            while (true) {
                // Final pass: after the screen has had the event, so a row or list that scrolled with
                // this drag has consumed it, and then it's theirs, not a back swipe.
                val event = awaitPointerEvent(PointerEventPass.Final)
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                if (!change.pressed || change.isConsumed) break
                val d = change.positionChange()
                dx += d.x
                dy += d.y
                if (abs(dy) > vertical && abs(dy) > abs(dx)) break
                if (dx > needed) {
                    if (SwipeBackHandlers.back()) change.consume()
                    break
                }
            }
        }
    }
}
