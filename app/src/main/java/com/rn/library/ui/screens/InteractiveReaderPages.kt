package com.rn.library.ui.screens

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.sin

internal fun shouldCompleteTurn(distance: Float, velocity: Float, width: Float): Boolean =
    width > 0 && abs(distance) > 0 && when {
        abs(velocity) > 650f -> distance * velocity > 0
        else -> abs(distance) >= width * .25f
    }

internal const val PAGE_TURN_MS = 400
internal const val VERTICAL_TURN_MS = 350

internal fun remainingTurnMillis(duration: Int, distance: Float): Int =
    if (distance <= 0f) 0 else (duration.coerceIn(100, 600) * distance.coerceAtMost(1f)).toInt().coerceAtLeast(100)

private class PageMotion(val from: Int, val to: Int, val sign: Float, val originY: Float = .75f) {
    // Read only in the layer/draw phase while animating. Do not recompose the book for each frame.
    var fraction by mutableFloatStateOf(0f)
}

// Clip in fold coordinates. Reuse the same drawing for the reversed side of the
// sheet, so turning a large image doesn't require an extra full-screen bitmap.
private fun Modifier.foldPage(frame: PageMotion) = drawWithContent {
    val progress = frame.fraction
    if (progress <= 0f) {
        drawContent()
        return@drawWithContent
    }
    if (progress >= 1f) return@drawWithContent
    val w = size.width
    val h = size.height
    val bend = sin(Math.PI * progress).toFloat()
    val left = frame.sign < 0
    val x = w * if (left) 1f - progress else progress
    val pivot = Offset(x, h / 2)
    val angle = -frame.sign * (frame.originY - .5f) * 18f * bend
    val flap = w * .27f * bend
    val shadow = w * .08f * bend
    val start = if (left) x - flap else x
    val end = start + flap
    rotate(angle, pivot) {
        clipRect(if (left) -w else x, -h, if (left) x else 2 * w, 2 * h) {
            rotate(-angle, pivot) { this@drawWithContent.drawContent() }
        }
        clipRect(start, -h, end, 2 * h) {
            scale(-1f, 1f, pivot) {
                rotate(-angle, pivot) { this@drawWithContent.drawContent() }
            }
            val shades = listOf(Color.Black.copy(.35f), Color.White.copy(.46f), Color.Black.copy(.18f))
            drawRect(Brush.horizontalGradient(if (left) shades else shades.reversed(), start, end),
                Offset(start, -h), Size(flap, 3 * h))
        }
        val outer = x - frame.sign * shadow
        drawRect(Brush.linearGradient(listOf(Color.Black.copy(.32f), Color.Transparent),
            Offset(x, 0f), Offset(outer, 0f)), Offset(minOf(x, outer), -h), Size(shadow, 3 * h))
    }
}

/** Both faces stay mounted through the drag and settling. Commit once on release. */
@Composable
internal fun InteractiveReaderPages(
    page: Int, count: Int, step: Int, rtl: Boolean, mode: String, duration: Int,
    enabled: Boolean, onTurn: (Int) -> Unit, edge: Float, onMenu: () -> Unit, gestures: Boolean = true,
    onMotion: (Boolean) -> Unit = {},
    content: @Composable (Int, Modifier, Boolean) -> Unit
) {
    val scope = rememberCoroutineScope()
    var motion by remember(mode, rtl, count, step) { mutableStateOf<PageMotion?>(null) }
    var previous by remember(mode, rtl, count, step) { mutableIntStateOf(page) }
    val currentPage by rememberUpdatedState(page)
    val turn by rememberUpdatedState(onTurn)
    val menu by rememberUpdatedState(onMenu)
    val durationNow by rememberUpdatedState(duration)
    val canInteract by rememberUpdatedState(enabled)

    // Start with the outgoing sheet in the very first frame of a button/tap turn.
    // A completed drag has already drawn part of this same transition.
    val pending = remember(page, mode, rtl, count, step) {
        if (mode == "none" || abs(page - previous) != step || previous !in 0 until count) null
        else motion?.takeIf { it.from == previous && it.to == page }
            ?: PageMotion(previous, page, if ((page > previous) != rtl) -1f else 1f)
    }
    suspend fun settle(sheet: PageMotion, end: Float) {
        val time = remainingTurnMillis(durationNow, abs(end - sheet.fraction))
        try {
            if (time > 0) animate(sheet.fraction, end, animationSpec = tween(time)) { value, _ ->
                sheet.fraction = value
            }
        } finally {
            if (motion === sheet) motion = null
        }
    }
    LaunchedEffect(page, mode, rtl, count, step) {
        previous = page
        motion = pending
        if (pending != null) settle(pending, 1f)
    }
    val reportMotion by rememberUpdatedState(onMotion)
    DisposableEffect(Unit) { onDispose { reportMotion(false) } }
    val turning = motion != null || previous != page
    SideEffect { reportMotion(turning) }
    val input = if (!enabled || !gestures) Modifier else Modifier.pointerInput(rtl, count, step, mode) {
        var dx = 0f
        var origin = .75f
        var start = -1
        val velocity = VelocityTracker()
        fun finish(cancelled: Boolean) {
            val sheet = motion ?: return
            if (sheet.from != start || currentPage != start) return
            start = -1
            if (!cancelled && canInteract && shouldCompleteTurn(dx, velocity.calculateVelocity().x, size.width.toFloat())) {
                // Commit now, so a new gesture always starts on the destination page.
                turn(sheet.to)
            } else if (mode == "none") motion = null
            else scope.launch { settle(sheet, 0f) }
        }
        try {
            detectHorizontalDragGestures(
                onDragStart = {
                    dx = 0f
                    start = currentPage
                    motion = null
                    origin = (it.y / size.height.coerceAtLeast(1)).coerceIn(0f, 1f)
                    velocity.resetTracking()
                },
                onDragCancel = { finish(true) },
                onDragEnd = { finish(false) }
            ) { change, amount ->
                if (start == currentPage) {
                    change.consume()
                    dx += amount
                    velocity.addPosition(change.uptimeMillis, change.position)
                    val target = start + if ((dx < 0f) != rtl) step else -step
                    if (target !in 0 until count || dx == 0f) motion = null
                    else {
                        val sheet = motion?.takeIf { it.to == target }
                            ?: PageMotion(start, target, if (dx < 0f) -1f else 1f, origin).also { motion = it }
                        sheet.fraction = (abs(dx) / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                    }
                }
            }
        } finally {
            if (start == currentPage && motion?.from == start) motion = null
        }
    }
    Box(Modifier.fillMaxSize().clipToBounds().then(input)) {
        val frame = if (previous != page) pending else motion
        // Keep a page's composition (and decoded image) when it becomes the moving sheet.
        val moving = frame != null && mode != "none"
        val incomingOnTop = mode == "overlay" || mode == "fade"
        val layers = when {
            frame == null || !moving -> listOf(page)
            incomingOnTop -> listOf(frame.from, frame.to)
            else -> listOf(frame.to, frame.from)
        }
        for (index in layers) key(index) {
            val sheet = Modifier.fillMaxSize()
            val transform = when {
                frame == null || !moving -> sheet
                mode == "flip" && index == frame.from -> sheet.foldPage(frame).graphicsLayer { }
                else -> sheet.graphicsLayer {
                    val f = frame.fraction
                    val incoming = index == frame.to
                    when (mode) {
                        "slide" -> translationX = frame.sign * size.width * (if (incoming) f - 1f else f)
                        "fade" -> if (incoming) alpha = f
                        "overlay" -> if (incoming) translationX = frame.sign * size.width * (f - 1f)
                            else alpha = 1f - .4f * f
                        "reveal" -> if (incoming) alpha = .6f + .4f * f
                            else translationX = frame.sign * size.width * f
                    }
                }
            }
            content(index, transform, enabled && !moving)
        }
        // During settling use screen coordinates, not the translated page's local tap zones.
        var pressed by remember { mutableStateOf(false) }
        if (enabled && (moving || pressed)) Box(Modifier.matchParentSize().pointerInput(edge, rtl, count, step) {
            detectTapGestures(onPress = {
                pressed = true
                try { tryAwaitRelease() } finally { pressed = false }
            }) { point ->
                val x = point.x / size.width.coerceAtLeast(1)
                if (x in edge..(1f - edge)) menu()
                else {
                    val next = currentPage + if ((x > .5f) != rtl) step else -step
                    if (next in 0 until count) turn(next)
                }
            }
        })
    }
}
