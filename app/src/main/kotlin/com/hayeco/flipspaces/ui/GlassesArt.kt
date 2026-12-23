package com.hayeco.flipspaces.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.dp
import com.hayeco.flipspaces.core.Look

/**
 * Unreleased (settings redesign): what Pocket XR is, in one picture: a pair of glasses and the windows that float over
 * them. Dark, with the windows only outlined, until glasses are plugged in ([lit]); then the lenses light and the windows
 * fill. It says the state before a word is read. Drawn in units of a 320 x 128 board; still once it has faded over.
 */
@Composable
internal fun GlassesArt(lit: Boolean, modifier: Modifier = Modifier) {
    val k by animateFloatAsState(if (lit) 1f else 0f, tween(420), label = "glasses")
    Box(
        modifier.fillMaxWidth().height(136.dp).clipToBounds().drawWithCache {
            val unit = minOf(size.width / 320f, size.height / 128f)
            val dx = (size.width - 320f * unit) / 2f
            val dy = (size.height - 128f * unit) / 2f
            onDrawBehind {
                translate(dx, dy) { scale(unit, unit, Offset.Zero) { board(k) } }
            }
        },
    )
}

private fun quad(x0: Float, top0: Float, bottom0: Float, x1: Float, top1: Float, bottom1: Float) = Path().apply {
    moveTo(x0, top0)
    lineTo(x1, top1)
    lineTo(x1, bottom1)
    lineTo(x0, bottom0)
    close()
}

private val LIGHT = Color(Look.ON_LIGHT)

private fun DrawScope.board(k: Float) {
    if (k > 0f) {
        // Flattened to fade out inside the board, so it has no edge.
        val glow = Color(Look.ON_MID)
        scale(1f, 0.4f, Offset(160f, 66f)) {
            drawCircle(
                Brush.radialGradient(0f to glow.copy(alpha = 0.42f * k), 0.5f to glow.copy(alpha = 0.14f * k), 0.8f to glow.copy(alpha = 0.03f * k), 1f to glow.copy(alpha = 0f), center = Offset(160f, 66f), radius = 155f),
                155f, Offset(160f, 66f),
            )
        }
    }
    // The windows: one ahead, one turned in at each side.
    window(quad(44f, 4f, 66f, 104f, 12f, 58f), k * 0.55f)
    window(quad(216f, 12f, 58f, 276f, 4f, 66f), k * 0.55f)
    val front = Path().apply { addRoundRect(RoundRect(Rect(112f, 8f, 208f, 62f), CornerRadius(5f))) }
    window(front, k)
    val line = Color.White.copy(alpha = 0.18f + 0.5f * k)
    drawLine(line, Offset(120f, 17f), Offset(146f, 17f), 2.4f, StrokeCap.Round)
    drawLine(line.copy(alpha = line.alpha * 0.55f), Offset(120f, 26f), Offset(196f, 26f), 1.8f, StrokeCap.Round)
    drawLine(line.copy(alpha = line.alpha * 0.55f), Offset(120f, 33f), Offset(182f, 33f), 1.8f, StrokeCap.Round)

    // The glasses, seen from the front.
    val frame = Color.White.copy(alpha = 0.30f + 0.25f * k)
    drawPath(Path().apply { moveTo(72f, 82f); quadraticTo(58f, 79f, 50f, 88f) }, frame, style = Stroke(4f, cap = StrokeCap.Round))
    drawPath(Path().apply { moveTo(248f, 82f); quadraticTo(262f, 79f, 270f, 88f) }, frame, style = Stroke(4f, cap = StrokeCap.Round))
    drawPath(Path().apply { moveTo(148f, 86f); quadraticTo(160f, 78f, 172f, 86f) }, frame, style = Stroke(4f, cap = StrokeCap.Round))
    lens(72f, false, k)
    lens(172f, true, k)
}

private fun DrawScope.window(shape: Path, k: Float) {
    drawPath(shape, Color(0xFF12151C))
    if (k > 0f) drawPath(shape, Brush.linearGradient(listOf(LIGHT.copy(alpha = 0.75f * k), Color(Look.ON_MID).copy(alpha = 0.6f * k), Color(Look.ON_EDGE).copy(alpha = 0.55f * k)), Offset(80f, 0f), Offset(230f, 80f)))
    drawPath(shape, Color.White.copy(alpha = 0.20f + 0.35f * k), style = Stroke(1.2f))
}

private fun DrawScope.lens(left: Float, right: Boolean, k: Float) {
    // Rounder at its outer bottom corner, as glasses are.
    val outer = CornerRadius(24f)
    val inner = CornerRadius(16f)
    val top = CornerRadius(11f)
    val shape = Path().apply {
        addRoundRect(RoundRect(Rect(left, 74f, left + 76f, 122f), topLeft = top, topRight = top, bottomRight = if (right) outer else inner, bottomLeft = if (right) inner else outer))
    }
    drawPath(shape, Color(0xFF0E1016))
    if (k > 0f) {
        for (i in 6 downTo 1) drawPath(shape, LIGHT.copy(alpha = 0.035f * k), style = Stroke(i * 3.4f))
        drawPath(shape, Brush.linearGradient(listOf(LIGHT.copy(alpha = k), Color(Look.ON_MID).copy(alpha = k), Color(Look.ON_EDGE).copy(alpha = k)), Offset(left, 74f), Offset(left + 60f, 126f)))
    }
    // A sheen across the glass.
    val sheen = Path().apply { moveTo(left + 18f, 74f); lineTo(left + 36f, 74f); lineTo(left + 14f, 122f); lineTo(left - 4f, 122f); close() }
    val cut = Path().apply { op(shape, sheen, androidx.compose.ui.graphics.PathOperation.Intersect) }
    drawPath(cut, Color.White.copy(alpha = 0.05f + 0.10f * k))
    drawPath(shape, Color.White.copy(alpha = 0.34f + 0.3f * k), style = Stroke(2.6f))
}

/** A window with its glow, in the colour and strength chosen: what the Space will draw round the window in use. */
@Composable
internal fun GlowPreview(argb: Int, percent: Int) {
    val strength by animateFloatAsState(percent / 100f, tween(160), label = "glow")
    Box(
        Modifier.fillMaxWidth().height(132.dp).clipToBounds().drawWithCache {
            val w = 148.dp.toPx()
            val h = 80.dp.toPx()
            val at = Offset((size.width - w) / 2f, (size.height - h) / 2f)
            val r = 10.dp.toPx()
            onDrawBehind {
                val color = Color(argb)
                halo(at, Size(w, h), r, 26.dp.toPx(), color, 0.85f * strength)
                drawRoundRect(Color(0xFF14171D), at, Size(w, h), CornerRadius(r))
                drawRoundRect(if (strength > 0f) color.copy(alpha = 0.35f + 0.65f * strength) else Color(Look.RIM_FOCUS), at, Size(w, h), CornerRadius(r), style = Stroke(1.5.dp.toPx()))
                val x = at.x + 14.dp.toPx()
                fun line(y: Float, len: Float, a: Float) = drawLine(Color.White.copy(alpha = a), Offset(x, at.y + y.dp.toPx()), Offset(x + len.dp.toPx(), at.y + y.dp.toPx()), 4.dp.toPx(), StrokeCap.Round)
                line(18f, 46f, 0.55f)
                line(34f, 118f, 0.18f)
                line(47f, 104f, 0.18f)
                line(60f, 74f, 0.18f)
            }
        },
    )
}
