package com.hayeco.flipspaces.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LogBundleScreenTest {
    private val info = LogBundle.Info("1.9.4", 363, "vivo V2562", "17 (API 37)", "XREAL One Pro+", "2026-12-27 07:12")

    @Test
    fun `the phone's text and display size go in the facts`() {
        val line = LogBundle.screenLine(360, 792, 640, 560, 1.3f, 300, "ru-RU")
        assertEquals("360x792 dp at 640 dpi (made for 560), text size 1.30, bold text (+300), language ru-RU", line)
        assertTrue(LogBundle.body(info.copy(screen = line)).contains("\nScreen: $line\n"))
        assertFalse(LogBundle.body(info).contains("Screen:"))
        assertEquals("411x905 dp at 560 dpi (made for 560), text size 1.00, language en-GB", LogBundle.screenLine(411, 905, 560, 560, 1f, null, "en-GB"))
    }
}
