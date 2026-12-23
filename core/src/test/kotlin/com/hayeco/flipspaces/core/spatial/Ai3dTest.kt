package com.hayeco.flipspaces.core.spatial

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** AI 3D: when a map is made, how the picture sits in it, the map's own clean-up ([DepthRefine]) and its motion ([DepthMotion]). */
class Ai3dTest {
    private val w = Ai3d.MODEL_W
    private val h = Ai3d.MODEL_H
    private val whole = floatArrayOf(0f, 0f, 1f, 1f)

    @Test
    fun theSpaceComesBeforeTheMaps() {
        assertEquals(Ai3d.PERIOD_MS, Ai3d.periodMs(ThermalGuard.NONE, 0.0, 0))
        assertEquals(Ai3d.PERIOD_MS * 2, Ai3d.periodMs(ThermalGuard.NONE, 0.05, 0))
        assertEquals(Ai3d.PERIOD_MS * 4, Ai3d.periodMs(ThermalGuard.NONE, 0.2, 0))
        assertEquals(Ai3d.PERIOD_MS * 8, Ai3d.periodMs(ThermalGuard.MODERATE, 0.2, 0))
        assertNull("too hot", Ai3d.periodMs(ThermalGuard.SEVERE, 0.0, 0))
        assertNull("a still picture", Ai3d.periodMs(ThermalGuard.NONE, 0.0, Ai3d.STILL_MS))
        assertTrue(Ai3d.steps(ThermalGuard.NONE, 0.2) < Ai3d.steps(ThermalGuard.NONE, 0.0))
    }

    @Test
    fun aMapFadesInBeforeTheNextOne() {
        assertEquals(0f, Ai3d.mix(0, 180, 0), 0f)
        assertEquals(1f, Ai3d.mix(180, 180, 0), 0f)
        assertEquals(1f, Ai3d.mix(75, 180, 100), 0f)
        assertEquals(1f, Ai3d.mix(5, 0, 0), 0f)
    }

    @Test
    fun aTallAndAWideWindowKeepTheirShape() {
        assertArrayEquals(whole, Ai3d.fitInside(1920, 1080), 0.001f)
        for ((tw, th) in listOf(1080 to 1920, 2560 to 1080, 1000 to 1000)) {
            val c = Ai3d.fitInside(tw, th)
            val shape = (c[2] - c[0]) * w / ((c[3] - c[1]) * h)
            assertEquals(tw.toFloat() / th, shape, 0.01f)
            // The matrix puts the picture's corners at the crop's.
            val m = Ai3d.cropMatrix(c)
            assertEquals(0f, m[0] * c[0] + m[12], 1e-4f)
            assertEquals(1f, m[0] * c[2] + m[12], 1e-4f)
            assertEquals(0f, m[5] * c[1] + m[13], 1e-4f)
            assertEquals(1f, m[5] * c[3] + m[13], 1e-4f)
        }
    }

    @Test
    fun nearerIsBrighterAndEdgesStayPut() {
        // A near square on a far ground, in the picture and in the model's output.
        val raw = FloatArray(w * h) { if (inSquare(it)) 6f else 2f }
        val rgb = IntArray(w * h) { if (inSquare(it)) 0xFFFFFF else 0x202020 }
        val map = DepthRefine(w, h).map(raw, rgb, whole)!!
        fun at(x: Int, y: Int) = map[y * w + x].toInt() and 0xFF
        assertTrue(at(112, 63) > 200)
        assertTrue(at(10, 10) < 55)
        assertTrue("the edge is sharp", at(84, 63) - at(76, 63) > 120)
        assertTrue(Ai3d.screenDepth(map, w, h, whole) in 0.35f..0.62f)
        assertEquals(0f, Ai3d.difference(map, map), 0f)
        assertTrue(Ai3d.difference(map, ByteArray(map.size)) > 0f)
    }

    @Test
    fun aPictureWithNoDepthMakesNoMap() {
        val grey = IntArray(w * h) { 0x808080 }
        val refine = DepthRefine(w, h)
        assertNull(refine.map(FloatArray(w * h) { 3f }, grey, whole))
        assertNull(refine.map(FloatArray(w * h) { if (it == 40) Float.NaN else it.toFloat() }, grey, whole))
        assertNotNull(refine.map(FloatArray(w * h) { it.toFloat() }, grey, whole))
    }

    @Test
    fun theMapFollowsThePicture() {
        val m = DepthMotion()
        assertFalse("nothing to compare with yet", m.sample(picture(0)))
        val mark = m.mark()
        assertTrue(m.sample(picture(3)))
        assertTrue(m.sample(picture(6)))
        m.show(mark)
        val f = FloatArray(DepthMotion.BLOCKS * 2)
        m.field(f)
        val middle = 2 * (4 * DepthMotion.COLS + 8)
        assertEquals("6 pixels to the right", 6f / DepthMotion.W, f[middle], 0.5f / DepthMotion.W)
        assertEquals(0f, f[middle + 1], 0.5f / DepthMotion.H)
        // A map made from the newest picture has nothing to follow.
        m.show(m.mark())
        m.field(f)
        assertEquals(0f, f[middle], 1e-6f)
        assertFalse("a still picture", m.sample(picture(6)))
        assertTrue(m.change < DepthMotion.NO_CHANGE)
    }

    @Test
    fun theMapBeforeKeepsItsOwnMoves() {
        val m = DepthMotion()
        m.sample(picture(0))
        val first = m.mark()
        m.sample(picture(3))
        val second = m.mark()
        m.sample(picture(5))
        m.show(first)
        m.show(second)
        val f = FloatArray(DepthMotion.BLOCKS * 4)
        m.fields(f)
        val middle = 4 * (4 * DepthMotion.COLS + 8)
        assertEquals("since the new map", 2f / DepthMotion.W, f[middle], 0.5f / DepthMotion.W)
        assertEquals("since the one before", 5f / DepthMotion.W, f[middle + 2], 0.5f / DepthMotion.W)
    }

    @Test
    fun aWanderingGuessOfAStillSceneIsHeld() {
        val rgb = IntArray(w * h) { if (inSquare(it)) 0xC0C0C0 else 0x404040 }
        val steady = DepthSteady(w, h)
        val first = steady.next(scene(1f, 0f), rgb).copyOf()
        assertTrue(steady.cut)
        // The model's own scale and offset change from one guess to the next: nothing in the scene did.
        for (k in 1..20) {
            val held = steady.next(scene(if (k % 2 == 0) 1.6f else 0.8f, if (k % 3 == 0) 2f else -1f), rgb)
            assertFalse(steady.cut)
            for (i in 0 until w * h step 97) assertEquals(first[i], held[i], 0.1f)
        }
    }

    @Test
    fun anotherSceneStartsOver() {
        val steady = DepthSteady(w, h)
        steady.next(scene(1f, 0f), IntArray(w * h) { 0x202020 })
        val held = steady.next(FloatArray(w * h) { 9f }, IntArray(w * h) { 0xE0E0E0 })
        assertTrue(steady.cut)
        assertEquals(9f, held[0], 0f)
        // A guess that is no number does not stay.
        steady.next(FloatArray(w * h) { Float.NaN }, IntArray(w * h) { 0x202020 })
        assertEquals(3f, steady.next(FloatArray(w * h) { 3f }, IntArray(w * h) { 0x202020 })[0], 0f)
    }

    /** A model's guess of the near square: [scale] and [offset] are its own, different each time. */
    private fun scene(scale: Float, offset: Float) = FloatArray(w * h) { (if (inSquare(it)) 6f else 2f) * scale + offset }

    @Test
    fun aCutIsNotMovement() {
        val m = DepthMotion()
        m.sample(picture(0))
        m.sample(picture(4))
        assertFalse("moved, all of it found again", m.cut)
        val next = picture(4000).also { p -> for (i in p.indices) p[i] = ((p[i].toInt() and 0xFF) / 3).toByte() }
        m.sample(next)
        assertTrue(m.cut)
        m.sample(next)
        assertFalse("the new scene goes on", m.cut)
        assertEquals(0f, Ai3d.rise(0), 0f)
        assertTrue(Ai3d.rise(100) < 0.05f)
        assertEquals(1f, Ai3d.rise(Ai3d.RISE_MS), 0f)
    }

    private fun inSquare(i: Int) = i % w in 80 until 144 && i / w in 40 until 86

    /** A random pattern, moved [by] pixels to the right. */
    private fun picture(by: Int): ByteArray {
        val out = ByteArray(DepthMotion.W * DepthMotion.H * 4)
        for (y in 0 until DepthMotion.H) for (x in 0 until DepthMotion.W) {
            val v = java.util.Random((y * 1000L + (x - by)) * 7919L).nextInt(256)
            for (c in 0..3) out[(y * DepthMotion.W + x) * 4 + c] = v.toByte()
        }
        return out
    }
}
