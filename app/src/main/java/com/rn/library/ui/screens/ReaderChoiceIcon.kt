package com.rn.library.ui.screens

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.unit.dp

/** Each icon uses a 36-unit viewport. Only the current transition previews motion. */
@Composable
internal fun ReaderChoiceIcon(symbol: String, selected: Boolean, tint: Color, modifier: Modifier = Modifier) {
    val rotation by animateFloatAsState(if (symbol == "landscape") 90f else 0f, tween(240), label = "phone")
    val emphasis by animateFloatAsState(if (selected) 1f else .83f, tween(160), label = "dash")
    val preview = if (selected && symbol in listOf("scroll", "flip", "slide", "reveal", "overlay", "fade")) {
        rememberInfiniteTransition(label = "pagePreview").animateFloat(0f, 1f,
            infiniteRepeatable(tween(if (symbol == "scroll") VERTICAL_TURN_MS else PAGE_TURN_MS, delayMillis = 600)), label = "progress")
    } else null
    Canvas(modifier.size(36.dp)) {
        scale(size.minDimension / 36f, pivot = Offset.Zero) {
            val f = preview?.value ?: 0f
            fun bar(x: Float, y: Float, length: Float, vertical: Boolean = false) {
                drawLine(tint, Offset(x, y), if (vertical) Offset(x, y + length) else Offset(x + length, y), 1.65f)
            }
            fun sheet(x: Float, y: Float, alpha: Float = 1f) {
                drawRoundRect(tint, Offset(x, y), Size(18f, 28f), CornerRadius(2f), alpha = alpha, style = Stroke(1.9f))
                repeat(4) { i ->
                    val top = y + 7f + i * 4.5f
                    drawLine(tint, Offset(x + 3.8f, top), Offset(x + 14.2f, top), 1.9f, alpha = alpha)
                }
            }
            when (symbol) {
                "hyphen" -> drawLine(tint, Offset(18 - 10 * emphasis, 18f), Offset(18 + 10 * emphasis, 18f),
                    3.2f, StrokeCap.Round)
                "auto", "portrait", "landscape" -> rotate(rotation, Offset(18f, 18f)) {
                    val x = if (symbol == "auto") 3f else 10f
                    drawRoundRect(tint, Offset(x, 4f), Size(16f, 28f), CornerRadius(2f), style = Stroke(1.9f))
                    bar(x + 3f, 8f, 10f)
                    bar(x + 3f, 28f, 10f)
                    if (symbol == "auto") clipRect(22f, 14f, 36f, 34f) {
                        drawRoundRect(tint, Offset(9f, 16f), Size(24f, 16f), CornerRadius(2f), style = Stroke(1.9f))
                        bar(29f, 19f, 10f, true)
                    }
                }
                "scroll" -> clipRect(6f, 3f, 30f, 33f) {
                    val y = -3f - 32f * f
                    sheet(9f, y)
                    sheet(9f, y + 32)
                    sheet(9f, y + 64)
                }
                "overlay", "slide", "reveal" -> clipRect(3f, 2f, 33f, 34f) {
                    val x = when (symbol) {
                        "overlay" -> 6f
                        "reveal" -> 4f
                        else -> 9f
                    }
                    val spacing = if (symbol == "reveal") 22f else 21f
                    val base = x - spacing * f
                    if (symbol == "slide") sheet(base - spacing, 4f)
                    if (symbol == "overlay") {
                        clipRect(3f, 2f, base + spacing - 2f, 34f) { sheet(x, 4f, 1f - f) }
                    } else sheet(base, 4f)
                    sheet(base + spacing, 4f)
                    sheet(base + 2 * spacing, 4f)
                }
                "flip" -> {
                    sheet(9f, 4f)
                    if (f > 0f && f < 1f) {
                        val x = 28f - 20f * f
                        val tilt = 6f * f * (1f - f)
                        drawLine(tint, Offset(x + tilt, 4f), Offset(x - tilt, 32f), 2f)
                        drawLine(tint, Offset(x + tilt - 4f, 4f), Offset(x - tilt, 32f), 1.3f)
                    }
                }
                "fade" -> sheet(9f, 4f, .25f + .75f * kotlin.math.abs(1 - 2 * f))
                else -> sheet(9f, 4f)
            }
        }
    }
}
