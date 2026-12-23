package com.hayeco.flipspaces.spatial

import android.content.Context
import android.os.Build
import com.hayeco.flipspaces.Log
import com.hayeco.flipspaces.core.RotatingLogFile
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * AI 3D's own small log, always in the zip of Send logs to Mike ([com.hayeco.flipspaces.SendLogs]) as `ai-3d.txt` (Mike,
 * 23 Dec 2026: users' logs of AI 3D, "so we can continue to improve it"). Its lines are in the app's log too, but that one's
 * older files are left out of a big zip, and some phones do not give an app its own log.
 *
 * Speeds, settings and the phone's chip only: never the picture, nor which app it came from. Written as each line comes,
 * off the calling thread, so the last line is there if a graphics driver takes the app down.
 */
internal object Ai3dLog {
    private const val TAG = "PocketXR/Ai3d"
    private const val BASE = "ai3d"
    private const val FILES = 2
    private const val MAX_BYTES = 1L * 1024 * 1024

    private val writer = Executors.newSingleThreadExecutor { r -> Thread(r, "fs-ai3d-log").apply { isDaemon = true; priority = Thread.MIN_PRIORITY } }
    private var file: RotatingLogFile? = null

    fun i(context: Context, line: String) {
        Log.i(TAG, line)
        put(context, line)
    }

    fun w(context: Context, line: String) {
        Log.w(TAG, line)
        put(context, line)
    }

    private fun put(context: Context, line: String) {
        val now = Date()
        val app = context.applicationContext
        writer.execute {
            runCatching {
                val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.ROOT).format(now)
                val f = file ?: open(app).also { file = it; it.write("$stamp ---- ${phone(app)} ----") }
                f.write("$stamp $line")
                f.flush()
            }
        }
    }

    private fun open(context: Context) = RotatingLogFile(File(context.filesDir, "logs"), BASE, MAX_BYTES, FILES)

    private fun phone(context: Context): String {
        val version = runCatching { context.packageManager.getPackageInfo(context.packageName, 0).let { "${it.versionName} (vc ${it.longVersionCode})" } }.getOrDefault("?")
        val chip = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) "${Build.SOC_MANUFACTURER} ${Build.SOC_MODEL}" else Build.HARDWARE
        return "Pocket XR $version, ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE}, chip $chip, ${Runtime.getRuntime().availableProcessors()} cores"
    }

    /** The whole log, oldest line first, or null when AI 3D has never run here. */
    fun text(context: Context): String? {
        // What is still on its way to the file, first.
        runCatching { writer.submit { }.get(2, TimeUnit.SECONDS) }
        val log = open(context)
        val lines = (FILES - 1 downTo 0).map { log.file(it) }.filter { it.isFile }.joinToString("") { it.readText() }.ifEmpty { return null }
        val s = SpaceStore(context)
        val now = if (!Ai3dModel.present(context)) "not in this build" else
            "${if (s.ai3d) "on for every window" else if (s.ai3dApps?.contains(" on\n") == true) "on for some apps" else "off"}, depth step ${s.ai3dStrength + 1}, ${if (s.ai3dProcessor) "processor" else "graphics chip"}, the Space's 3D ${if (s.stereo) "on" else "off"}"
        return "AI 3D when these logs were sent: $now\n\n$lines"
    }
}
