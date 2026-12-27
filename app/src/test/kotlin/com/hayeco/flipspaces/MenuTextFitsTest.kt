package com.hayeco.flipspaces

import android.app.Application
import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.lang.reflect.Proxy

/**
 * Anton Kravchenko's screenshot, 27 Dec 2026 (a vivo at 384 dp wide, in Russian): the second line of "Подключите очки, чтобы
 * запустить Пространство." at the top of the Menu was sliced off, as the header was 48 dp high whatever it held. No text
 * in the Menu may be taller than the room its row gives it, in any language or at a larger text size.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MenuTextFitsTest {
    private val app: Application get() = ApplicationProvider.getApplicationContext()

    private fun host(answers: Map<String, Any?>): PadHost =
        Proxy.newProxyInstance(PadHost::class.java.classLoader, arrayOf(PadHost::class.java)) { proxy, m, args ->
            val t = m.returnType
            when {
                m.name == "equals" -> proxy === args?.get(0)
                m.name == "hashCode" -> System.identityHashCode(proxy)
                m.name == "toString" -> "menu host"
                m.name in answers -> answers[m.name]
                t == java.lang.Boolean.TYPE -> false
                t == Integer.TYPE -> 0
                t == java.lang.Float.TYPE -> 0f
                t == java.lang.Long.TYPE -> 0L
                t == java.lang.Double.TYPE -> 0.0
                t == List::class.java -> emptyList<Any>()
                t == String::class.java -> ""
                t == Pair::class.java -> null
                t.isEnum -> t.enumConstants!![0]
                else -> null
            }
        } as PadHost

    /** Each text whose lines reach below its own view, or below any view round it up to the Menu's body. */
    private fun cutOff(body: ViewGroup): List<String> {
        val out = ArrayList<String>()
        fun walk(v: View) {
            if (v.visibility != View.VISIBLE) return
            if (v is TextView && v.text.isNotEmpty() && v.layout != null) {
                var top = v.totalPaddingTop
                var bottom = top + v.layout.height
                var at: View = v
                while (true) {
                    if (bottom > at.height + 1 || top < -1) {
                        out += "\"${v.text}\" ($top to $bottom in ${at.javaClass.simpleName} ${at.height} high)"
                        break
                    }
                    if (at === body) break
                    top += at.top
                    bottom += at.top
                    at = at.parent as? View ?: break
                }
            }
            if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
        }
        walk(body)
        return out
    }

    private fun check(font: Float) {
        val found = ArrayList<String>()
        for (lang in listOf("en", "de", "es", "fr", "it", "ja", "ko", "pt", "pt-rBR", "ru", "b+zh+Hans", "b+zh+Hant")) {
            RuntimeEnvironment.setQualifiers("$lang-w384dp-h845dp-xxhdpi")
            RuntimeEnvironment.setFontScale(font)
            app.getSharedPreferences("trackpad", Context.MODE_PRIVATE).edit().apply {
                for (s in com.hayeco.flipspaces.core.pointer.TrackpadMenu.Section.entries) putBoolean(s.key, true)
            }.commit()
            for ((name, answers) in listOf("no glasses" to emptyMap(), "connected" to mapOf("glassesConnected" to true), "windows" to mapOf<String, Any?>("spaceActive" to true, "windowCount" to 3))) {
                val screen = PadScreen(app, host(answers)).apply { openDrawer() }
                val body = PadScreen::class.java.getDeclaredField("drawerBody").apply { isAccessible = true }.get(screen) as ViewGroup
                (body.parent as? ViewGroup)?.removeView(body)
                val w = (356 * app.resources.displayMetrics.density).toInt()
                body.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
                body.layout(0, 0, body.measuredWidth, body.measuredHeight)
                cutOff(body).forEach { found += "$lang, $name: $it" }
            }
        }
        assertEquals(found.distinct().joinToString("\n"), 0, found.size)
    }

    @Test
    fun `no text in the Menu is cut off at the usual text size`() = check(1f)

    @Test
    fun `no text in the Menu is cut off at a larger text size`() = listOf(1.3f, 2f).forEach { check(it) }
}
