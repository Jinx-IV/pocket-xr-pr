package com.hayeco.flipspaces.core.spatial

/**
 * AI 3D (experimental, off by default): the focused window's flat picture shown with depth. A depth model
 * (Depth-Anything-V2-Small) guesses how near each part of the picture is ([DepthRefine]), a motion field carries that map
 * along with the picture until the next one ([DepthMotion]), and each eye's pass shifts the picture by it.
 *
 * The method, the shader and most of the numbers are MUYYUM's, from their fork of Pocket XR (Discussion 456, GPLv3), tuned
 * there on an Adreno 650. Changed here: off until asked for, one model size, gentler steps, a rate that gives way sooner
 * when the Space misses frames, and nothing in the window shader while it is off.
 */
object Ai3d {
    /**
     * The model's input and its map, pixels. Both sides are multiples of 14 (the model's patch), so the map comes back
     * exactly this size.
     */
    const val MODEL_W = 224
    const val MODEL_H = 126

    /** The model's file, in the app's assets only in builds made with it (docs/AI-3D.md). */
    const val MODEL_FILE = "ai3d/dav2s_224x126_fp32.tflite"

    /** The shift at full depth for each eye, as a share of the picture's width. The first test build's
     * middle step was 0.018: a smaller shift leaves less to make up behind a near edge, which is what smears. */
    private val STRENGTH = floatArrayOf(0.005f, 0.009f, 0.013f, 0.018f, 0.025f)
    const val DEFAULT_STRENGTH = 2
    val strengthSteps: Int get() = STRENGTH.size

    fun clampStrength(step: Int): Int = step.coerceIn(0, STRENGTH.lastIndex)
    fun strength(step: Int): Float = STRENGTH[clampStrength(step)]

    /** A new map at most this often, ms, with nothing in the way. */
    const val PERIOD_MS = 100L

    /** A picture unchanged for this long keeps the map it has. */
    const val STILL_MS = 1_200L

    /** A new map fades in over this long. */
    const val FADE_MS = 180L

    /**
     * A new scene is flat until its own first map is in, about a quarter of a second, and its depth then grows over this
     * long. Shown at once, the picture was seen to turn 3D after each cut (Mike, 23 Dec 2026).
     */
    const val RISE_MS = 1_000L

    /** How much of the depth a scene has, 0 to 1, [sinceMs] after its first map; slow to start and to finish. */
    fun rise(sinceMs: Long): Float {
        val x = (sinceMs.toFloat() / RISE_MS).coerceIn(0f, 1f)
        return x * x * (3f - 2f * x)
    }

    /** How far the depth on the window's surface eases to the newest map's: quicker, the whole picture is seen to slide. */
    const val SCREEN_LEAN = 0.03f

    /** The shares of the Space's frames missed from which the maps come half, then a quarter, as often. */
    const val MISS_SOME = 1.0 / 60.0
    const val MISS_MANY = 0.10

    /** How long to leave between maps, or null for none at all: severe heat, or a picture that has stopped changing. */
    fun periodMs(thermal: Int, missShare: Double, stillMs: Long): Long? {
        if (thermal >= ThermalGuard.SEVERE || stillMs >= STILL_MS) return null
        val load = when {
            missShare >= MISS_MANY -> 4L
            missShare > MISS_SOME -> 2L
            else -> 1L
        }
        return PERIOD_MS * load * (if (thermal >= ThermalGuard.MODERATE) 2L else 1L)
    }

    /** How many steps the shader takes from near to far: fewer, a little coarser, while the phone is warm or behind. */
    fun steps(thermal: Int, missShare: Double): Int = if (thermal >= ThermalGuard.MODERATE || missShare >= MISS_MANY) 10 else 16

    /** How far a map shown for [sinceMs] has faded in, 0 to 1, eased out. The fade ends before the next map is due. */
    fun mix(sinceMs: Long, fadeMs: Long, intervalMs: Long): Float {
        val fade = if (intervalMs > 0L) minOf(fadeMs, intervalMs * 3L / 4L) else fadeMs
        val x = if (fade <= 0L) 1f else (sinceMs.toFloat() / fade).coerceIn(0f, 1f)
        return 1f - (1f - x) * (1f - x)
    }

    /**
     * Where a [texW] by [texH] picture sits in the model's input, as [u0, v0, u1, v1] of it: the whole picture, centred, its
     * edge pixels continued over what is left, so a tall or a very wide window is not squashed.
     */
    fun fitInside(texW: Int, texH: Int, modelW: Int = MODEL_W, modelH: Int = MODEL_H): FloatArray {
        if (texW <= 0 || texH <= 0) return floatArrayOf(0f, 0f, 1f, 1f)
        val model = modelW.toFloat() / modelH
        val picture = texW.toFloat() / texH
        return if (picture < model) {
            val p = (1f - (picture / model).coerceIn(0.15f, 1f)) / 2f
            floatArrayOf(p, 0f, 1f - p, 1f)
        } else {
            val q = (1f - (model / picture).coerceIn(0.15f, 1f)) / 2f
            floatArrayOf(0f, q, 1f, 1f - q)
        }
    }

    /** The column-major texture matrix that draws the picture into [crop] of the model's input. */
    fun cropMatrix(crop: FloatArray): FloatArray {
        val sx = 1f / (crop[2] - crop[0])
        val sy = 1f / (crop[3] - crop[1])
        return floatArrayOf(sx, 0f, 0f, 0f, 0f, sy, 0f, 0f, 0f, 0f, 1f, 0f, -crop[0] * sx, -crop[1] * sy, 0f, 1f)
    }

    /** Mean absolute difference of two maps, 0 to 1. */
    fun difference(a: ByteArray, b: ByteArray): Float {
        if (a.isEmpty() || a.size != b.size) return 0f
        var sum = 0L
        for (i in a.indices) sum += kotlin.math.abs((a[i].toInt() and 0xFF) - (b[i].toInt() and 0xFF))
        return sum.toFloat() / (a.size * 255f)
    }

    /**
     * The depth that stays on the window's own surface: just past the middle one (the 55th of 100) of the picture inside
     * [crop], its outer edges and a film's black bars left out.
     */
    fun screenDepth(map: ByteArray, w: Int, h: Int, crop: FloatArray): Float {
        val uw = crop[2] - crop[0]
        val vh = crop[3] - crop[1]
        val x0 = ((crop[0] + uw * 0.06f) * w).toInt().coerceIn(0, w - 1)
        val x1 = ((crop[0] + uw * 0.94f) * w).toInt().coerceIn(x0 + 1, w)
        val y0 = ((crop[1] + vh * 0.12f) * h).toInt().coerceIn(0, h - 1)
        val y1 = ((crop[1] + vh * 0.88f) * h).toInt().coerceIn(y0 + 1, h)
        val hist = IntArray(256)
        for (y in y0 until y1) for (x in x0 until x1) hist[map[y * w + x].toInt() and 0xFF]++
        val target = (x1 - x0) * (y1 - y0) * 55 / 100
        var seen = 0
        for (v in 0..255) {
            seen += hist[v]
            if (seen > target) return (v / 255f).coerceIn(0.35f, 0.62f)
        }
        return 0.5f
    }
}
