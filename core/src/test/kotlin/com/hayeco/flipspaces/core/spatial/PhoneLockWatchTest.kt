package com.hayeco.flipspaces.core.spatial

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneLockWatchTest {
    private val fine = PhoneLockWatch.Sample(locked = false, awake = true, phoneDisplay = 2, glassesDisplay = 2)

    @Test
    fun `the first sample is said and the same again is not`() {
        val w = PhoneLockWatch()
        val first = w.sample(fine, 1_000)!!
        assertFalse(first.askWhy)
        assertEquals("lock watch: phone not locked, awake, its screen on, the glasses' display on", first.line)
        assertNull(w.sample(fine, 1_500))
    }

    @Test
    fun `a lock with the screen still on is said and asks why`() {
        val w = PhoneLockWatch()
        w.sample(fine, 0)
        val c = w.sample(fine.copy(locked = true), 14_250)!!
        assertTrue(c.askWhy)
        assertEquals("lock watch: phone locked, awake, its screen on, the glasses' display on (as before for 14.2 s)", c.line)
    }

    @Test
    fun `an always-on clock and glasses going dark ask why`() {
        val w = PhoneLockWatch()
        w.sample(fine, 0)
        val doze = w.sample(fine.copy(phoneDisplay = 3), 500)!!
        assertTrue(doze.askWhy)
        assertTrue("in doze (always-on)" in doze.line)
        assertTrue(w.sample(fine.copy(phoneDisplay = 3, glassesDisplay = 1), 1_000)!!.askWhy)
    }

    @Test
    fun `an unlock and an unplug are said without asking why`() {
        val w = PhoneLockWatch()
        w.sample(fine.copy(locked = true), 0)
        assertFalse(w.sample(fine, 4_400)!!.askWhy)
        val gone = w.sample(fine.copy(glassesDisplay = PhoneLockWatch.NO_DISPLAY), 5_000)!!
        assertFalse(gone.askWhy)
        assertTrue("the glasses' display gone" in gone.line)
    }

    @Test
    fun `a Space that starts on a locked phone asks why`() {
        assertTrue(PhoneLockWatch().sample(fine.copy(locked = true), 0)!!.askWhy)
    }

    @Test
    fun `the reason is one line without repeats`() {
        assertEquals("nothing read", PhoneLockWatch.reasonLine(" \n"))
        assertEquals("mWakefulness=Dozing; mLastSleepReason=timeout", PhoneLockWatch.reasonLine("  mWakefulness=Dozing\n\n mLastSleepReason=timeout\n  mWakefulness=Dozing\n"))
        assertEquals(20, PhoneLockWatch.reasonLine("x".repeat(50), max = 20).length)
    }

    @Test
    fun `a lock is told apart from a phone found locked`() {
        val w = PhoneLockWatch()
        val open = PhoneLockWatch.Sample(locked = false, awake = true, phoneDisplay = 2, glassesDisplay = 2)
        assertEquals(false, w.sample(open.copy(locked = true), 0)!!.justLocked)
        assertEquals(false, w.sample(open, 500)!!.justLocked)
        assertEquals(true, w.sample(open.copy(locked = true), 1_000)!!.justLocked)
        assertEquals(false, w.sample(open.copy(locked = true, awake = false), 1_500)!!.justLocked)
    }
}
