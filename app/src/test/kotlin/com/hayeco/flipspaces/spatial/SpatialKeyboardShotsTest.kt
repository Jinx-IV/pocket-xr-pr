package com.hayeco.flipspaces.spatial

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.test.core.app.ApplicationProvider
import com.hayeco.flipspaces.core.spatial.AccentStrip
import com.hayeco.flipspaces.core.spatial.KeyArrangement
import com.hayeco.flipspaces.core.spatial.KeyMod
import com.hayeco.flipspaces.core.spatial.KeyboardItem
import com.hayeco.flipspaces.core.spatial.KeyboardLayout
import com.hayeco.flipspaces.core.spatial.SpaceKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Unreleased: pictures of the spatial keyboard as [SpaceKeyboardPainter] paints it, on black as the glasses show it, in
 * app/build/outputs/panel-shots; and that its keys come out as Android's key events.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w412dp-h915dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SpatialKeyboardShotsTest {
    private val app: Application = ApplicationProvider.getApplicationContext()

    @Before
    fun fonts() {
        com.hayeco.flipspaces.ui.LookType.init(app)
        com.hayeco.flipspaces.FlipSpacesApp::class.java.getDeclaredField("started").apply { isAccessible = true }.set(null, null)
    }

    private fun picture(w: Float, h: Float, paint: (Canvas) -> Unit): Bitmap =
        Bitmap.createBitmap(w.toInt(), h.toInt(), Bitmap.Config.ARGB_8888).also { paint(Canvas(it)) }

    private fun save(name: String, b: Bitmap) {
        val dir = File("build/outputs/panel-shots").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun shoot(name: String, a: KeyArrangement, shift: Boolean, window: String?, pinned: Boolean = false, launcher: Boolean = false) {
        val l = KeyboardLayout.of(a)
        val card = picture(KeyboardLayout.WIDTH_PX, KeyboardLayout.HEIGHT_PX) { SpaceKeyboardPainter.paint(it, l, shift, shift) }
        val header = picture(KeyboardLayout.WIDTH_PX, KeyboardLayout.HEADER_H) {
            SpaceKeyboardPainter.paintHeader(it, l, SpaceKeyboardPainter.title(launcher, window), launcher || window != null, pinned)
        }
        Canvas(card).drawBitmap(header, 0f, 0f, null)
        for (z in l.keys) assertTrue("${z.item} is drawn", card.getPixel(z.cx.toInt(), z.top.toInt() + 12) ushr 24 > 200)
        save(name, card)
    }

    @Test
    fun drawTheKeyboard() {
        shoot("kb-lower", KeyArrangement.QWERTY, false, "Messages")
        shoot("kb-shift", KeyArrangement.QWERTY, true, null, pinned = true)
        shoot("kb-azerty", KeyArrangement.AZERTY, false, null, launcher = true)
        val e = KeyboardLayout.of(KeyArrangement.QWERTY).keys.first { ((it.item as KeyboardItem.Key).key as? SpaceKey.Type)?.lower == 'e' }
        val strip = AccentStrip(0, e, "èéêë".toList(), 1)
        save("kb-accents", picture(strip.right - strip.left, KeyboardLayout.ACCENT_H) { SpaceKeyboardPainter.paintAccents(it, strip) })
    }

    @Test
    @Config(qualifiers = "ru-w412dp-h915dp-xxhdpi")
    fun russian() = shoot("kb-ru", KeyArrangement.QWERTY, false, "Telegram")

    @Test
    @Config(qualifiers = "de-w412dp-h915dp-xxhdpi")
    fun german() = shoot("kb-de", KeyArrangement.QWERTZ, false, null)

    @Test
    fun shortcutsAreRealKeyCombinations() {
        val keys = SpaceKeyboardKeys()
        val t = keys.press(SpaceKey.Plain.LEFT, setOf(KeyMod.CTRL, KeyMod.SHIFT))
        assertEquals(6, t.size)
        assertEquals(android.view.KeyEvent.KEYCODE_CTRL_LEFT, t.first().keyCode)
        assertEquals(android.view.KeyEvent.KEYCODE_DPAD_LEFT, t[2].keyCode)
        assertEquals(android.view.KeyEvent.META_CTRL_ON or android.view.KeyEvent.META_SHIFT_ON, t[2].metaState and (android.view.KeyEvent.META_CTRL_ON or android.view.KeyEvent.META_SHIFT_ON))
        assertTrue(keys.press(SpaceKey.CapsLock, emptySet()).isEmpty())
        assertNotNull(keys)
    }
}
