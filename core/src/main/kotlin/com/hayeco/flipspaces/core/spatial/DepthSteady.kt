package com.hayeco.flipspaces.core.spatial

import kotlin.math.abs
import kotlin.math.sqrt

/**
 * AI 3D: holds the depth steady from one map to the next. The model sees one picture at a time and guesses afresh, on a
 * scale of its own, so on a scene that is not moving its depth still wanders, and the picture shifts with it. Here the depth
 * so far is moved along with the picture ([DepthMotion]), each new guess is put on its scale, and it is mixed in slowly where
 * the picture is as expected, quickly where it is not.
 *
 * A scene cut is told from the picture itself. Told from the maps, as in the first test build, the model's own wandering
 * passed for cuts and threw the whole picture sideways each time (Mike, 23 Dec 2026: "adjusting the video constantly").
 *
 * One thread at a time.
 */
class DepthSteady(private val w: Int, private val h: Int) {
    private val n = w * h
    private val luma = FloatArray(n)
    private val before = FloatArray(n)
    private val moved = FloatArray(n)
    private val held = FloatArray(n)
    private val carried = FloatArray(n)
    private val motion = DepthMotion()
    private val field = FloatArray(DepthMotion.BLOCKS * 2)
    private val small = ByteArray(DepthMotion.W * DepthMotion.H * 4)
    private val bins = IntArray(BINS)
    private var binsBefore = IntArray(BINS)
    private var have = false

    /** The last picture began a new scene, or was the first. */
    var cut = true
        private set

    /** Another window: nothing seen so far means anything for it. */
    fun reset() {
        have = false
        motion.reset()
    }

    /** The depth to show for the model's [raw] guess from [rgb], both top row first; the array is reused by the next call. */
    fun next(raw: FloatArray, rgb: IntArray): FloatArray {
        look(rgb)
        val followed = follow(rgb)
        if (cut) {
            raw.copyInto(held)
        } else {
            if (followed) carry()
            mix(raw)
        }
        luma.copyInto(before)
        bins.copyInto(binsBefore)
        // A guess with a value that is no number is not built on.
        have = held.all { it.isFinite() }
        return held
    }

    /** The picture's brightness, how far each part of it has changed, and whether it is another scene. */
    private fun look(rgb: IntArray) {
        bins.fill(0)
        var sum = 0f
        for (i in 0 until n) {
            val c = rgb[i]
            val y = (0.299f * ((c shr 16) and 0xFF) + 0.587f * ((c shr 8) and 0xFF) + 0.114f * (c and 0xFF)) / 255f
            luma[i] = y
            bins[(y * BINS).toInt().coerceIn(0, BINS - 1)]++
            moved[i] = if (have) abs(y - before[i]) else 0f
            sum += moved[i]
        }
        var apart = 0
        for (b in 0 until BINS) apart += abs(bins[b] - binsBefore[b])
        cut = !have || (sum / n > CUT_CHANGE && apart.toFloat() / (2 * n) > CUT_LIGHT)
    }

    /** The picture's moves since the last one into [field]; false when it has not moved. */
    private fun follow(rgb: IntArray): Boolean {
        for (y in 0 until DepthMotion.H) for (x in 0 until DepthMotion.W) {
            val x0 = x * w / DepthMotion.W
            val y0 = y * h / DepthMotion.H
            val x1 = minOf(x0 + 1, w - 1)
            val y1 = minOf(y0 + 1, h - 1)
            val a = rgb[y0 * w + x0]
            val b = rgb[y0 * w + x1]
            val c = rgb[y1 * w + x0]
            val d = rgb[y1 * w + x1]
            val o = (y * DepthMotion.W + x) * 4
            for (k in 0..2) {
                val s = 16 - 8 * k
                small[o + k] = ((((a shr s) and 0xFF) + ((b shr s) and 0xFF) + ((c shr s) and 0xFF) + ((d shr s) and 0xFF)) / 4).toByte()
            }
        }
        motion.show(motion.mark())
        if (!motion.sample(small)) return false
        motion.field(field)
        return true
    }

    /** The depth so far, and the brightness it came with, moved to where the picture is now; what has changed is seen again. */
    private fun carry() {
        for (y in 0 until h) for (x in 0 until w) {
            // The block field, read between its blocks' middles.
            val fx = ((x + 0.5f) / w * DepthMotion.COLS - 0.5f).coerceIn(0f, DepthMotion.COLS - 1f)
            val fy = ((y + 0.5f) / h * DepthMotion.ROWS - 0.5f).coerceIn(0f, DepthMotion.ROWS - 1f)
            val bx = fx.toInt().coerceAtMost(DepthMotion.COLS - 2)
            val by = fy.toInt().coerceAtMost(DepthMotion.ROWS - 2)
            val i = 2 * (by * DepthMotion.COLS + bx)
            val below = i + 2 * DepthMotion.COLS
            val dx = between(field[i], field[i + 2], field[below], field[below + 2], fx - bx, fy - by) * w
            val dy = between(field[i + 1], field[i + 3], field[below + 1], field[below + 3], fx - bx, fy - by) * h
            val sx = (x - dx).coerceIn(0f, w - 1f)
            val sy = (y - dy).coerceIn(0f, h - 1f)
            val px = sx.toInt().coerceAtMost(w - 2)
            val py = sy.toInt().coerceAtMost(h - 2)
            val j = py * w + px
            val at = y * w + x
            carried[at] = between(held[j], held[j + 1], held[j + w], held[j + w + 1], sx - px, sy - py)
            moved[at] = abs(luma[at] - between(before[j], before[j + 1], before[j + w], before[j + w + 1], sx - px, sy - py))
        }
        carried.copyInto(held)
    }

    private fun between(a: Float, b: Float, c: Float, d: Float, x: Float, y: Float): Float {
        val top = a + (b - a) * x
        return top + (c + (d - c) * x - top) * y
    }

    private fun mix(raw: FloatArray) {
        // The guess's own scale and offset, from the parts that have not changed; from everything when little is still.
        var still = 0
        for (i in 0 until n) if (moved[i] < STILL) still++
        val limit = if (still >= n / 10) STILL else Float.MAX_VALUE
        var count = 0
        var a = 0.0
        var b = 0.0
        for (i in 0 until n) if (moved[i] < limit) {
            count++
            a += raw[i]
            b += held[i]
        }
        val meanNew = a / count
        val meanOld = b / count
        a = 0.0
        b = 0.0
        for (i in 0 until n) if (moved[i] < limit) {
            a += (raw[i] - meanNew) * (raw[i] - meanNew)
            b += (held[i] - meanOld) * (held[i] - meanOld)
        }
        val scale = if (a > 1e-9 && b > 1e-9) sqrt(b / a).coerceIn(0.5, 2.0) else 1.0
        for (y in 0 until h) for (x in 0 until w) {
            val i = y * w + x
            // The most changed of the pixel and its four neighbours, so an edge that moves takes both its sides along.
            var m = moved[i]
            if (x > 0) m = maxOf(m, moved[i - 1])
            if (x < w - 1) m = maxOf(m, moved[i + 1])
            if (y > 0) m = maxOf(m, moved[i - w])
            if (y < h - 1) m = maxOf(m, moved[i + w])
            val take = SLOW + (QUICK - SLOW) * ((m - STILL) / (CHANGED - STILL)).coerceIn(0f, 1f)
            held[i] += (((raw[i] - meanNew) * scale + meanOld).toFloat() - held[i]) * take
        }
    }

    private companion object {
        const val BINS = 16
        const val STILL = 0.02f
        const val CHANGED = 0.12f
        const val SLOW = 0.08f
        const val QUICK = 0.6f

        /** A cut changes the picture this much on average and moves this share of it to other brightnesses. */
        const val CUT_CHANGE = 0.10f
        const val CUT_LIGHT = 0.21f
    }
}
