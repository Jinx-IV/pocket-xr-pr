package com.hayeco.flipspaces

import com.hayeco.flipspaces.ui.LabelWords
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Unreleased (settings redesign): the Settings screens' new strings in every language, and the older ones they take apart
 * at a colon ([LabelWords]): "Window glow: 70 %" is a name at the left and a value at the right.
 */
class SettingsTranslationsTest {
    private val res = sequenceOf(File("src/main/res"), File("app/src/main/res")).first { it.isDirectory }
    private val string = Regex("""<string name="([^"]*)"[^>]*>(.*?)</string>""", RegexOption.DOT_MATCHES_ALL)
    private val place = Regex("""%\d+\$[sd]""")

    private fun read(file: File) = string.findAll(file.readText()).associate { it.groupValues[1] to it.groupValues[2] }
    private fun settings(folder: String) = read(File(res, "$folder/settings_strings.xml"))
    private fun all(folder: String): Map<String, String> =
        File(res, folder).listFiles { f -> f.name.endsWith(".xml") }!!.fold(emptyMap()) { m, f -> m + read(f) }

    private val english = settings("values")
    private val translated = res.listFiles { f -> f.isDirectory && f.name.startsWith("values-") && File(f, "strings.xml").isFile }!!.map { it.name }.sorted()

    @Test
    fun everyLanguageHasEveryStringWithItsPlaces() {
        assertEquals(13, translated.size)
        for (folder in translated) {
            val t = settings(folder)
            assertEquals(folder, english.keys, t.keys)
            for ((key, text) in english) {
                assertTrue("$folder $key is empty", t.getValue(key).isNotBlank())
                assertEquals("$folder $key", place.findAll(text).map { it.value }.toList(), place.findAll(t.getValue(key)).map { it.value }.toList())
                if (text.count { it == ' ' } >= 4) assertTrue("$folder $key is still English", t.getValue(key) != text)
            }
        }
        assertEquals(settings("values-b+zh+Hans"), settings("values-zh-rCN"))
        assertEquals(settings("values-b+zh+Hant"), settings("values-zh-rTW"))
        assertEquals(settings("values-pt"), settings("values-pt-rBR"))
    }

    @Test
    fun whatIsTakenApartHasTwoPartsInEveryLanguage() {
        val keys = listOf(
            "home_head_tracking_on", "home_head_tracking_off", "home_recenter_tilt_on", "home_recenter_tilt_off",
            "home_steady_6dof_on", "home_steady_6dof_on_user", "home_steady_6dof_off", "home_max_windows",
            "home_screen_size_2d", "home_screen_size_3d", "home_window_glow_percent", "home_window_glow_off", "set_eye_mm",
            "home_hand_ray", "home_look_and_pinch", "wallpaper_brightness", "head_display_delay",
            "hands_gesture_point", "hands_gesture_click", "hands_gesture_move", "hands_gesture_resize", "hands_gesture_scroll",
            "hands_gesture_menu", "hands_gesture_all",
        )
        val wrong = (listOf("values") + translated).flatMap { folder ->
            val t = all(folder)
            keys.filter { k -> t[k] == null || LabelWords.split(t.getValue(k)).second == null }.map { "$folder $it: ${t[it]}" }
        }
        assertEquals(wrong.joinToString("\n"), 0, wrong.size)
    }

    @Test
    fun aLabelTakenApart() {
        val size = LabelWords.of("Glasses screen size in 2D: 100 % (54.5 by 32.3 degrees)")
        assertEquals("Glasses screen size in 2D", size.name)
        assertEquals("100 %", size.value)
        assertEquals("54.5 by 32.3 degrees", size.more)
        assertEquals("眼距", LabelWords.of("眼距：63 毫米").name)
        assertEquals("63 毫米", LabelWords.of("眼距：63 毫米").value)
        assertNull(LabelWords.of("Tap sensitivity 100 %").value)
        assertEquals("Windows stay put", LabelWords.withoutState("On: windows stay put"))
        assertNotNull(LabelWords.split("Hand ray: the hand aims").second)
    }
}
