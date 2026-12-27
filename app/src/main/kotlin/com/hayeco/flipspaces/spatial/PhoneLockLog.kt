package com.hayeco.flipspaces.spatial

import android.app.KeyguardManager
import android.content.Context
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.PowerManager
import android.os.SystemClock
import android.view.Display
import com.hayeco.flipspaces.Log
import com.hayeco.flipspaces.core.ShizukuStatus
import com.hayeco.flipspaces.core.spatial.PhoneLockWatch
import com.hayeco.flipspaces.core.spatial.ResizeLockGuard
import com.hayeco.flipspaces.platform.ShizukuBridge

/**
 * Unreleased: writes [PhoneLockWatch]'s lines to the log while the Space is up, so Send logs shows a phone that locked
 * and Android's reason for it. Android tells an app nothing of a lock without a permission only the system has, so the
 * state is read twice a second, on its own thread. Callers are on the main thread.
 */
object PhoneLockLog {
    private const val TAG = "FlipSpaces/Lock"
    private const val EVERY_MS = 500L

    /** A lock can itself stop the Space: watched this much longer, so that change is still said. */
    private const val AFTER_STOP_MS = 3_000L

    private val handler by lazy { Handler(HandlerThread("FlipSpacesLock").apply { isDaemon = true; start() }.looper) }
    private var tick: Runnable? = null

    /** Shell reads have their own thread: a slow dump must not hold up the next sample. */
    private val shell by lazy { java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "FlipSpacesLockWhy").apply { isDaemon = true } } }

    /** Whether this phone locks when a window's display changes size. Made on first use, kept for the process. */
    @Volatile private var guard: ResizeLockGuard? = null

    fun resizeGuard(context: Context): ResizeLockGuard = guard ?: synchronized(this) {
        guard ?: ResizeLockGuard(SpaceStore(context).resizeLockGuard, Build.MODEL, Build.FINGERPRINT).also {
            guard = it
            Log.i(TAG, "a window's new size on this phone (${Build.MODEL}): ${it.way.name.lowercase()}")
        }
    }

    fun spaceStarted(context: Context, glassesDisplay: Int) {
        val app = context.applicationContext
        tick?.let { handler.removeCallbacks(it) }
        val watch = PhoneLockWatch()
        tick = object : Runnable {
            override fun run() {
                runCatching { look(app, watch, glassesDisplay) }.onFailure { Log.w(TAG, "lock watch: not read (${it.javaClass.simpleName}: ${it.message})") }
                handler.postDelayed(this, EVERY_MS)
            }
        }.also { handler.post(it) }
    }

    fun spaceStopped() {
        val ending = tick ?: return
        tick = null
        handler.postDelayed({ handler.removeCallbacks(ending) }, AFTER_STOP_MS)
    }

    private fun look(context: Context, watch: PhoneLockWatch, glassesDisplay: Int) {
        val displays = context.getSystemService(DisplayManager::class.java)
        val change = watch.sample(
            PhoneLockWatch.Sample(
                locked = context.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true,
                awake = context.getSystemService(PowerManager::class.java)?.isInteractive != false,
                phoneDisplay = displays?.getDisplay(Display.DEFAULT_DISPLAY)?.state ?: PhoneLockWatch.NO_DISPLAY,
                glassesDisplay = displays?.getDisplay(glassesDisplay)?.state ?: PhoneLockWatch.NO_DISPLAY,
            ),
            SystemClock.elapsedRealtime(),
        ) ?: return
        if (change.justLocked) {
            val awake = context.getSystemService(PowerManager::class.java)?.isInteractive != false
            val resizes = resizeGuard(context)
            resizes.locked(SystemClock.uptimeMillis(), awake)?.let {
                Log.i(TAG, "lock watch: $it")
                SpaceStore(context).resizeLockGuard = resizes.saved
            }
        }
        Log.i(TAG, change.line + if (change.askWhy) "; Trackpad keeps the screen on: ${if (SpaceStore(context).trackpadKeepsScreenOn) "on" else "off"}" else "")
        if (change.askWhy) shell.execute { why(context) }
    }

    private fun why(context: Context) {
        val status = ShizukuBridge.status(context)
        if (status != ShizukuStatus.READY) {
            Log.i(TAG, "lock watch: Android's reason not read (${status.label})")
            return
        }
        runCatching { ShizukuBridge.shell(PhoneLockWatch.REASON_COMMAND) }
            .onSuccess { Log.i(TAG, "lock watch: Android says: ${PhoneLockWatch.reasonLine(it.output)}") }
            .onFailure { Log.w(TAG, "lock watch: Android's reason not read (${it.javaClass.simpleName}: ${it.message})") }
    }
}
