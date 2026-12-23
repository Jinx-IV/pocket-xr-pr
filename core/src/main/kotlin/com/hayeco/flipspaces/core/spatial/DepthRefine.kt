package com.hayeco.flipspaces.core.spatial

/**
 * The depth model's output made into a map the window's shader can use: 0 (far) to 255 (near). Stretched between its own
 * 2nd and 98th of 100, softened, pulled onto the picture's edges by a guided filter, and evened out over text so letters do
 * not bend. After MUYYUM's fork of Pocket XR ([Ai3d]). Keeps its buffers between maps; one thread at a time.
 */
class DepthRefine(private val w: Int, private val h: Int) {
    private val n = w * h
    private val depth = FloatArray(n)
    private val luma = FloatArray(n)
    private val edged = FloatArray(n)
    private val flat = FloatArray(n)
    private val mask = FloatArray(n)
    private val t = Array(9) { FloatArray(n) }
    private val hist = IntArray(BINS)
    private val pad = FloatArray(maxOf(w, h) + 2 * MAX_RADIUS)

    private var lo = Float.NaN
    private var hi = Float.NaN

    /** The spread of the model's output last used. Under [FLAT_RANGE] it is one value plus noise (a dark menu), not depth. */
    var range = 1f
        private set

    /** A cut or another window: the eased ends of the stretch start over. */
    fun reset() {
        lo = Float.NaN
        hi = Float.NaN
    }

    /** The map for [raw] (the model's output) and the [rgb] picture it was made from, both [w] by [h], top row first. */
    fun map(raw: FloatArray, rgb: IntArray, crop: FloatArray): ByteArray? {
        for (v in raw) if (!v.isFinite()) return null
        stretch(raw, crop)
        if (range < FLAT_RANGE) return null
        soften(depth)
        for (i in 0 until n) {
            val c = rgb[i]
            luma[i] = (0.299f * ((c shr 16) and 0xFF) + 0.587f * ((c shr 8) and 0xFF) + 0.114f * (c and 0xFF)) / 255f
        }
        guided(luma, depth, maxOf(3, w / 56), 6e-4f, edged)
        val text = textMask()
        if (text) guided(edged, edged, maxOf(5, w / 36), 3e-3f, flat)
        val out = ByteArray(n)
        for (i in 0 until n) {
            val m = if (text) mask[i] * 0.55f else 0f
            val v = (edged[i] * (1f - m) + (if (text) flat[i] * m else 0f)).coerceIn(0f, 1f)
            // Near and far a little further apart than the model has them.
            val relief = 0.62f * v + 0.38f * v * v * (3f - 2f * v)
            out[i] = (relief * 255f + 0.5f).toInt().coerceIn(0, 255).toByte()
        }
        return out
    }

    private fun stretch(raw: FloatArray, crop: FloatArray) {
        val x0 = (crop[0] * w).toInt().coerceIn(0, w - 1)
        val x1 = kotlin.math.ceil(crop[2] * w).toInt().coerceIn(x0 + 1, w)
        val y0 = (crop[1] * h).toInt().coerceIn(0, h - 1)
        val y1 = kotlin.math.ceil(crop[3] * h).toInt().coerceIn(y0 + 1, h)
        var min = Float.POSITIVE_INFINITY
        var max = Float.NEGATIVE_INFINITY
        for (y in y0 until y1) for (x in x0 until x1) {
            val v = raw[y * w + x]
            if (v < min) min = v
            if (v > max) max = v
        }
        if (max - min >= 1e-4f) {
            hist.fill(0)
            val k = (BINS - 1) / (max - min)
            for (y in y0 until y1) for (x in x0 until x1) hist[((raw[y * w + x] - min) * k).toInt().coerceIn(0, BINS - 1)]++
            val count = (x1 - x0) * (y1 - y0)
            val a = min + bin((0.02 * (count - 1)).toInt()) / k
            val b = min + bin(kotlin.math.ceil(0.98 * (count - 1)).toInt()) / k
            // Eased from map to map: taken as they come, the whole depth breathes on a still scene.
            if (lo.isNaN()) {
                lo = a
                hi = b
            } else {
                lo += (a - lo) * LEAN
                hi += (b - hi) * LEAN
            }
            range = hi - lo
        } else {
            range = 0f
            return
        }
        val inv = 1f / maxOf(range, 1e-4f)
        for (i in 0 until n) depth[i] = ((raw[i] - lo) * inv).coerceIn(0f, 1f)
    }

    private fun bin(at: Int): Int {
        var seen = 0
        for (b in hist.indices) {
            seen += hist[b]
            if (seen > at) return b
        }
        return hist.lastIndex
    }

    /** A 3 by 3 blur, 1 2 1 each way. */
    private fun soften(d: FloatArray) {
        val s = t[0]
        for (y in 0 until h) {
            val r = y * w
            for (x in 0 until w) s[r + x] = (d[r + maxOf(x - 1, 0)] + 2f * d[r + x] + d[r + minOf(x + 1, w - 1)]) * 0.25f
        }
        for (y in 0 until h) {
            val u = maxOf(y - 1, 0) * w
            val b = minOf(y + 1, h - 1) * w
            for (x in 0 until w) d[y * w + x] = (s[u + x] + 2f * s[y * w + x] + s[b + x]) * 0.25f
        }
    }

    /** Where the picture is full of fine edges (text), 0 to 1 in [mask]; false when nowhere is. */
    private fun textMask(): Boolean {
        val e = t[0]
        for (y in 0 until h) {
            val r = y * w
            val u = maxOf(y - 1, 0) * w
            val b = minOf(y + 1, h - 1) * w
            for (x in 0 until w) {
                e[r + x] = kotlin.math.abs(4f * luma[r + x] - luma[r + maxOf(x - 1, 0)] - luma[r + minOf(x + 1, w - 1)] - luma[u + x] - luma[b + x])
            }
        }
        box(e, e, 3)
        var most = 0f
        for (i in 0 until n) {
            mask[i] = ((e[i] - TEXT_FROM) / (TEXT_FULL - TEXT_FROM)).coerceIn(0f, 1f)
            if (mask[i] > most) most = mask[i]
        }
        return most > 0.02f
    }

    /** The guided filter: [src] smoothed, but kept to [guide]'s edges. */
    private fun guided(guide: FloatArray, src: FloatArray, r: Int, eps: Float, out: FloatArray) {
        val (mg, ms, gg, gs) = t
        for (i in 0 until n) {
            gg[i] = guide[i] * guide[i]
            gs[i] = guide[i] * src[i]
        }
        box(guide, mg, r)
        box(src, ms, r)
        box(gg, gg, r)
        box(gs, gs, r)
        val a = t[4]
        val b = t[5]
        for (i in 0 until n) {
            a[i] = (gs[i] - mg[i] * ms[i]) / (maxOf(gg[i] - mg[i] * mg[i], 0f) + eps)
            b[i] = ms[i] - a[i] * mg[i]
        }
        box(a, a, r)
        box(b, b, r)
        for (i in 0 until n) out[i] = a[i] * guide[i] + b[i]
    }

    /** The mean over a square [r] out each way, the picture mirrored at its edges; [out] may be [src]. */
    private fun box(src: FloatArray, out: FloatArray, r: Int) {
        val s = t[8]
        for (y in 0 until h) line(src, y * w, 1, w, r, s, y * w)
        for (x in 0 until w) line(s, x, w, h, r, out, x)
    }

    private fun line(src: FloatArray, from: Int, step: Int, len: Int, r: Int, out: FloatArray, to: Int) {
        val k = 2 * r + 1
        for (i in 0 until len + 2 * r) {
            var j = i - r
            if (j < 0) j = -j
            if (j >= len) j = 2 * len - 2 - j
            pad[i] = src[from + j.coerceIn(0, len - 1) * step]
        }
        var sum = 0f
        for (i in 0 until k) sum += pad[i]
        out[to] = sum / k
        for (i in 1 until len) {
            sum += pad[i + k - 1] - pad[i - 1]
            out[to + i * step] = sum / k
        }
    }

    companion object {
        const val FLAT_RANGE = 0.02f
        private const val BINS = 512
        private const val LEAN = 0.04f
        private const val MAX_RADIUS = 16
        private const val TEXT_FROM = 0.032f
        private const val TEXT_FULL = 0.095f
    }
}
