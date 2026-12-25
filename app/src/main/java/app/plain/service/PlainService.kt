package app.plain.service

import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import android.widget.Toast
import app.plain.PauseActivity
import app.plain.R
import app.plain.core.Prompt
import app.plain.core.ownerOf
import app.plain.model

/**
 * Notices which app is in front, and nothing else: it only receives window changes and has no
 * access to window content.
 */
class PlainService : AccessibilityService() {
    private val handler = Handler(Looper.getMainLooper())
    private val check = Runnable(::evaluate)
    private val warn = Runnable {
        Toast.makeText(this, resources.getQuantityString(R.plurals.minutes_left, 1, 1), Toast.LENGTH_SHORT).show()
    }
    private var receiver: BroadcastReceiver? = null
    private var front: String? = null

    override fun onServiceConnected() {
        current = this
        model.onLimitsChanged = {
            schedulePlaybackStops()
            evaluate()
        }
        schedulePlaybackStops()
        if (receiver != null) return
        receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (intent.action == Intent.ACTION_SCREEN_ON) model.catchUp()
                evaluate()
            }
        }.also {
            val filter = IntentFilter(Intent.ACTION_USER_PRESENT).apply {
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_SCREEN_OFF)
            }
            registerReceiver(it, filter)
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString() ?: return
        val cls = event.className?.toString() ?: return
        if (cls == PauseActivity::class.java.name) return
        if (!isActivity(pkg, cls, event.isFullScreen)) return
        front = pkg
        lookAgain()
    }

    private fun lookAgain() {
        val pkg = front ?: return
        model.sessions.onForeground(ShortsService.keyFor(pkg), SystemClock.elapsedRealtime())
        evaluate()
    }

    /** Keyboards, dialogs, menus and the notification shade also report window changes; skip those. */
    private fun isActivity(pkg: String, cls: String, fullScreen: Boolean): Boolean {
        if (pkg == "android" || pkg == "com.android.systemui") return false
        return try {
            packageManager.getActivityInfo(ComponentName(pkg, cls), 0)
            true
        } catch (_: PackageManager.NameNotFoundException) {
            // Either a plain window of a visible app, or an app that has no launcher icon. The second kind also
            // has small windows over other apps, like Samsung's side panel, and those leave the app where it is.
            fullScreen && !cls.startsWith("android.") && !cls.startsWith("androidx.") && !isVisible(pkg)
        }
    }

    private fun isVisible(pkg: String): Boolean = try {
        packageManager.getApplicationInfo(pkg, 0)
        true
    } catch (_: PackageManager.NameNotFoundException) {
        false
    }

    // A picture-in-picture player can outlive the foreground activity. Keep its deadline
    // separate from the foreground check, which is cancelled on every window change.
    private val playback = Handler(Looper.getMainLooper())

    private fun schedulePlaybackStops() {
        playback.removeCallbacksAndMessages(null)
        val now = SystemClock.elapsedRealtime()
        for ((key, end) in model.sessions.snapshot) {
            if (end <= now || key != ownerOf(key) || key !in model.prefs.value.rules.limited) continue
            playback.postDelayed({
                // A feed shares its player with ordinary videos. Never pause another video
                // just because a previously visited feed ran out of time.
                if (model.sessions.foreground != key) QuietService.pausePlayback(key)
            }, end - now)
        }
    }

    private fun evaluate() {
        handler.removeCallbacks(check)
        handler.removeCallbacks(warn)
        // Unlocking brings us back here.
        if (!getSystemService(PowerManager::class.java).isInteractive ||
            getSystemService(KeyguardManager::class.java).isKeyguardLocked
        ) return model.onFront(null, paused = true)
        if (PauseActivity.visible || ShortsService.leaving) return model.onFront(null, paused = true)

        val now = SystemClock.elapsedRealtime()
        model.settleUsage()
        val prompt = model.sessions.prompt(now, model.limits())
        if (prompt != null) {
            model.onFront(null, paused = true)
            if (prompt !is Prompt.Ask) {
                QuietService.pausePlayback(ownerOf(prompt.pkg))
            }
            PauseActivity.show(this, prompt)
            return
        }
        model.onFront(model.sessions.foreground)
        model.sessions.nextCheck(now, model.limits())?.let { left ->
            handler.postDelayed(check, left + 20)
            if (left > WARN_FROM_MS) handler.postDelayed(warn, left - 60_000)
        }
    }

    override fun onInterrupt() = Unit

    override fun onUnbind(intent: Intent?): Boolean {
        shutDown()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        shutDown()
        super.onDestroy()
    }

    private fun shutDown() {
        if (current === this) {
            current = null
            model.onLimitsChanged = {}
            model.onFront(null)
        }
        handler.removeCallbacks(check)
        handler.removeCallbacks(warn)
        playback.removeCallbacksAndMessages(null)
        receiver?.let(::unregisterReceiver)
        receiver = null
    }

    companion object {
        private var current: PlainService? = null

        /** Short videos inside the app in front began or ended. */
        fun feedChanged() {
            current?.lookAgain()
        }

        fun sessionChanged() {
            current?.evaluate()
        }

        /** Short sessions end without a warning. */
        private const val WARN_FROM_MS = 100_000L

        val isRunning: Boolean get() = current != null

        /** Android 8 has no way for an app to lock the screen without asking for the PIN afterwards. */
        val canLock: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P

        fun lockScreen(): Boolean =
            canLock && current?.performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN) ?: false

        fun openQuickSettings(): Boolean = current?.performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS) ?: false

        fun showRecents(): Boolean = current?.performGlobalAction(GLOBAL_ACTION_RECENTS) ?: false

        fun openNotifications(): Boolean = current?.performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS) ?: false

        /** Read from system settings, because the service may be enabled but not yet connected. */
        fun isEnabled(context: Context): Boolean = current != null || context.hasAccessibility(PlainService::class.java)
    }
}
