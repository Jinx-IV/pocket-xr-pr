package com.hayeco.flipspaces.core.spatial

import com.hayeco.flipspaces.core.AppEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.awt.Font
import java.awt.font.FontRenderContext
import java.io.File

/** Anton Kravchenko's video, 27 Dec 2026 (1.9.3 in Russian): the Back question's text cut off and its third button missing. */
class CardTextTest {
    private val res = listOf(File("../app/src/main/res"), File("app/src/main/res")).first { it.isDirectory }
    private val regular: Font by lazy { File(res, "font/inter_regular.ttf").inputStream().use { Font.createFont(Font.TRUETYPE_FONT, it) } }
    private val frc = FontRenderContext(null, true, true)
    private val measure: (String, Float) -> Float = { s, px -> regular.deriveFont(px).getStringBounds(s, frc).width.toFloat() }

    private val cards = listOf(
        PanelCard.AskBack("Huawei Health"),
        PanelCard.AppClosed("Chrome", "crash"),
        PanelCard.MovedToNewerWindow("Chrome"),
        PanelCard.MovedSwitchOff("Chrome"),
        PanelCard.SwitchApp("Chrome", emptyList<AppEntry>(), 1.6f),
    )

    @Test
    fun `every pill button of every card has a label to draw it with`() {
        cards.forEach { c -> assertTrue("$c", c.buttons.count { it.app == null } <= PanelCard.MAX_PILLS) }
        assertEquals(3, PanelCard.AskBack("Chrome").buttons.size)
    }

    @Test
    fun `the detail fits on its rows in every language, never cut`() {
        val keys = listOf("spatial_card_back_question_cancel", "spatial_card_moved_newest", "spatial_card_no_apps_pinned", "spatial_card_pinned_or_all", "spatial_card_app_crashed")
        var checked = 0
        res.listFiles { f -> f.isDirectory && f.name.startsWith("values") }.orEmpty().forEach { dir ->
            val text = File(dir, "strings.xml").takeIf { it.isFile }?.readText() ?: return@forEach
            keys.forEach { key ->
                val s = Regex("""<string name="$key"[^>]*>(.*?)</string>""").find(text)?.groupValues?.get(1)?.replace("\\'", "'") ?: return@forEach
                // Chinese, Japanese and Korean are drawn by Android's own fonts.
                if (regular.canDisplayUpTo(s) != -1) return@forEach
                val fit = CardText.detail(s, measure)
                assertFalse("${dir.name} $key: $fit", fit.cut)
                assertEquals("${dir.name} $key", s, fit.lines.joinToString(" "))
                assertTrue("${dir.name} $key", fit.lines.size <= 2 && fit.lines.all { measure(it, fit.size) <= CardText.room() })
                checked++
            }
        }
        assertTrue("checked $checked", checked > 20)
    }

    @Test
    fun `two rows fit in the detail's texture and stay clear of the title and the buttons`() {
        assertTrue(2 * 1.3f * CardText.TEXT_PX <= CardText.DETAIL_H)
        cards.forEach { c ->
            val half = CardText.detailHeight(c.detailH) / 2f
            assertTrue("$c title", c.titleV + c.titleH / 2f <= c.detailV - half + 1e-4f)
            assertTrue("$c buttons", c.detailV + half <= c.buttons.minOf { it.v0 })
        }
    }
}
