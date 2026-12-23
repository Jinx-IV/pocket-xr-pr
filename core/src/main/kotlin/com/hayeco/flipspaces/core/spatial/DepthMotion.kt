package com.hayeco.flipspaces.core.spatial

import kotlin.math.abs

/**
 * AI 3D's motion field: how far each block of the picture has moved since the shown depth map's own picture, so the map can
 * follow the picture between maps. The picture comes in small ([W] by [H] luma), each [CELL] pixel block is looked for in the
 * sample before within [SEARCH] pixels, and the moves add up. A block that is found nowhere (new content, a cut) eases back
 * to no move instead of jumping. After MUYYUM's fork of Pocket XR ([Ai3d]).
 */
class DepthMotion {
    private var luma = ByteArray(W * H)
    private var before = ByteArray(W * H)
    private var have = false

    private val totalX = FloatArray(BLOCKS)
    private val totalY = FloatArray(BLOCKS)
    private var baseX = FloatArray(BLOCKS)
    private var baseY = FloatArray(BLOCKS)
    private var olderX = FloatArray(BLOCKS)
    private var olderY = FloatArray(BLOCKS)
    private val scratch = FloatArray(BLOCKS)
    private val shiftX = FloatArray(BLOCKS)
    private val shiftY = FloatArray(BLOCKS)
    private val olderShiftX = FloatArray(BLOCKS)
    private val olderShiftY = FloatArray(BLOCKS)

    /** The mean change of the picture between the last two samples, 0 to 1. */
    var change = 1f
        private set

    /** The mean sideways move now, pixels of the sample. */
    val meanShift: Float get() = shiftX.sumOf { abs(it).toDouble() }.toFloat() / BLOCKS

    /** Another window: nothing seen so far means anything for it. */
    fun reset() {
        have = false
        change = 1f
        for (a in arrayOf(totalX, totalY, shiftX, shiftY, olderShiftX, olderShiftY)) a.fill(0f)
        baseX = FloatArray(BLOCKS)
        baseY = FloatArray(BLOCKS)
        olderX = baseX
        olderY = baseY
    }

    /** The moves so far, for a picture taken now; given back in [show] with the map made from it. */
    fun mark(): Pair<FloatArray, FloatArray> = totalX.copyOf() to totalY.copyOf()

    /** The map made from the picture at [mark] is the one shown from now on. */
    fun show(mark: Pair<FloatArray, FloatArray>) {
        olderX = baseX
        olderY = baseY
        baseX = mark.first
        baseY = mark.second
        shifts()
    }

    /** Takes a sample, [W] by [H] RGBA rows in the texture's order; true when the field changed. */
    fun sample(rgba: ByteArray): Boolean {
        val t = before
        before = luma
        luma = t
        var diff = 0L
        for (i in 0 until W * H) {
            val o = i * 4
            val y = ((rgba[o].toInt() and 0xFF) * 77 + (rgba[o + 1].toInt() and 0xFF) * 151 + (rgba[o + 2].toInt() and 0xFF) * 28) shr 8
            luma[i] = y.toByte()
            diff += abs(y - (before[i].toInt() and 0xFF))
        }
        if (!have) {
            have = true
            change = 1f
            return false
        }
        change = diff.toFloat() / (W * H * 255f)
        if (change < NO_CHANGE) return false
        for (by in 0 until ROWS) for (bx in 0 until COLS) match(bx, by)
        shifts()
        return true
    }

    private fun match(bx: Int, by: Int) {
        val x0 = bx * CELL
        val y0 = by * CELL
        var best = Int.MAX_VALUE
        var bestSad = Int.MAX_VALUE
        var mx = 0
        var my = 0
        for (dy in maxOf(-SEARCH, -y0)..minOf(SEARCH, H - CELL - y0)) {
            for (dx in maxOf(-SEARCH, -x0)..minOf(SEARCH, W - CELL - x0)) {
                val sad = sad(x0, y0, dx, dy)
                // A small move is preferred: a flat area matches everywhere, and its depth should hold.
                val cost = sad + (abs(dx) + abs(dy)) * 2
                if (cost < best) {
                    best = cost
                    bestSad = sad
                    mx = dx
                    my = dy
                }
            }
        }
        val i = by * COLS + bx
        val rx = totalX[i] - baseX[i]
        val ry = totalY[i] - baseY[i]
        if (bestSad <= SAD_OK) {
            // Found at (x0 + mx) in the sample before, so the picture has moved by -mx since.
            totalX[i] = baseX[i] + (rx - mx).coerceIn(-MAX_SHIFT, MAX_SHIFT)
            totalY[i] = baseY[i] + (ry - my).coerceIn(-MAX_SHIFT, MAX_SHIFT)
        } else {
            totalX[i] = baseX[i] + rx * 0.85f
            totalY[i] = baseY[i] + ry * 0.85f
        }
    }

    private fun sad(x0: Int, y0: Int, dx: Int, dy: Int): Int {
        var sum = 0
        var y = 0
        while (y < CELL) {
            val a = (y0 + y) * W + x0
            val b = (y0 + y + dy) * W + x0 + dx
            var x = 0
            while (x < CELL) {
                sum += abs((luma[a + x].toInt() and 0xFF) - (before[b + x].toInt() and 0xFF))
                x += TAP
            }
            y += TAP
        }
        return sum
    }

    private fun shifts() {
        smooth(totalX, baseX, shiftX)
        smooth(totalY, baseY, shiftY)
        smooth(totalX, olderX, olderShiftX)
        smooth(totalY, olderY, olderShiftY)
    }

    /** The moves since the shown map, each block's evened out with its neighbours': one bad match must not tear the depth. */
    private fun smooth(total: FloatArray, base: FloatArray, out: FloatArray) {
        for (i in 0 until BLOCKS) scratch[i] = (total[i] - base[i]).coerceIn(-MAX_SHIFT, MAX_SHIFT)
        for (y in 0 until ROWS) for (x in 0 until COLS) {
            var s = 0f
            for (dy in -1..1) for (dx in -1..1) {
                s += scratch[(y + dy).coerceIn(0, ROWS - 1) * COLS + (x + dx).coerceIn(0, COLS - 1)]
            }
            out[y * COLS + x] = s / 9f
        }
    }

    /** The field as floats for a two-channel texture: x and y as shares of the sample's width and height. */
    fun field(out: FloatArray) {
        for (i in 0 until BLOCKS) {
            out[2 * i] = shiftX[i] / W
            out[2 * i + 1] = shiftY[i] / H
        }
    }

    /**
     * [field] for the shown map and, in the third and fourth channel, for the one it fades in from: that one was made from
     * an earlier picture, so it has further to move. Moved by the new one's shifts, moving edges jumped at every map.
     */
    fun fields(out: FloatArray) {
        for (i in 0 until BLOCKS) {
            out[4 * i] = shiftX[i] / W
            out[4 * i + 1] = shiftY[i] / H
            out[4 * i + 2] = olderShiftX[i] / W
            out[4 * i + 3] = olderShiftY[i] / H
        }
    }

    companion object {
        /** Half the model's input each way, so both come from one chain of smaller pictures. */
        const val W = Ai3d.MODEL_W / 2
        const val H = Ai3d.MODEL_H / 2
        const val CELL = 7
        const val COLS = W / CELL
        const val ROWS = H / CELL
        const val BLOCKS = COLS * ROWS
        const val SEARCH = 7
        private const val TAP = 3
        private const val SAD_OK = 18 * 9
        private const val MAX_SHIFT = 48f

        /** A picture changed less than this has not moved. */
        const val NO_CHANGE = 0.002f
    }
}
