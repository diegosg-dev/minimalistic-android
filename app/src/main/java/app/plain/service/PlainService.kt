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
import app.plain.PauseActivity
import app.plain.R
import app.plain.core.Prompt
import app.plain.core.Site
import app.plain.core.ownerOf
import app.plain.model

/**
 * Notices which app is in front, and nothing else: it only receives window changes and has no
 * access to window content.
 */
class PlainService : AccessibilityService() {
    private val handler = Handler(Looper.getMainLooper())
    /** Runs when something ends for the app in front, so what it finds has only just begun. */
    private val check = Runnable { evaluate(ended = true) }
    private val line = TimeLine(this)
    private val notice = Notice(this)
    private val warn = Runnable { notice.show(resources.getQuantityString(R.plurals.minutes_left, 1, 1)) }
    private val calls by lazy {
        Calls(this) { on ->
            // It may have come to the front a moment before the call could be noticed.
            if (on) PauseActivity.stepAside()
            evaluate()
        }
    }
    /** Whether the window in front is one that a call is made in. */
    private var callScreen = false
    private var receiver: BroadcastReceiver? = null
    private var front: String? = null
    /** The package that really has the screen: a website that was installed as an app is drawn by its browser. */
    private var browser: String? = null
    /** What each app was last showing, by package: a video that goes on in a small window belongs to that. */
    private val showed = HashMap<String, String>()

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
        calls.start()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString() ?: return
        val cls = event.className?.toString() ?: return
        if (cls == PauseActivity::class.java.name) return
        if (!isActivity(pkg, cls, event.isFullScreen)) return
        front = if (isWebApp(pkg, cls)) model.webAppInFront() ?: pkg else pkg
        callScreen = isCallScreen(cls)
        val back = pkg != browser
        // Asks Android, so only when another app has come to the front.
        val fromApp = back && browser != null && !isHome(browser)
        browser = pkg
        model.cameToFront(pkg)
        // The website that was left open in a tab is not what is on the screen now, or perhaps not any more.
        if (cls == SiteService.SEARCH_PAGE) {
            if (back) SiteService.cameFrom(fromApp)
            SiteService.show(pkg, null)
        } else if (back) SiteService.cameBack(pkg, fromApp)
        lookAgain()
    }

    private fun isHome(pkg: String?) = pkg == packageName || pkg == packageManager.resolveActivity(
        Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), PackageManager.MATCH_DEFAULT_ONLY,
    )?.activityInfo?.packageName

    private fun lookAgain() {
        val pkg = front ?: return
        val inside = ShortsService.keyFor(pkg)
        val place = model.placeOf(pkg)
        val site = SiteService.keyFor(pkg)
        val key = if (place != pkg) place else site ?: inside
        showed[browser ?: pkg] = key
        // A website in a tab is still in the browser, whose own limits go on.
        model.sessions.onForeground(key, SystemClock.elapsedRealtime(), if (key == site) pkg else ownerOf(key))
        evaluate()
    }

    /** The window of a browser that shows an installed website, without anything of the browser. */
    private fun isWebApp(pkg: String, cls: String) = "WebApkActivity" in cls && !model.isWebApp(pkg)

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

    /** Stops what may no longer play, and looks again when the next session ends or closed hours begin. */
    private fun schedulePlaybackStops() {
        playback.removeCallbacksAndMessages(null)
        QuietService.stopPlayback()
        val now = SystemClock.elapsedRealtime()
        val limits = model.limits()
        val next = limits.rules.limited.flatMap { listOfNotNull(model.sessions.remaining(it, now), limits.closesIn(it)) }.minOrNull() ?: return
        playback.postDelayed(::schedulePlaybackStops, next + 20)
    }

    private fun evaluate() = evaluate(ended = false)

    private fun evaluate(ended: Boolean) {
        if (!goesOn(ended)) line.hide()
    }

    /** Whether the app in front may simply go on. */
    private fun goesOn(ended: Boolean): Boolean {
        handler.removeCallbacks(check)
        handler.removeCallbacks(warn)
        // Unlocking brings us back here.
        if (!getSystemService(PowerManager::class.java).isInteractive ||
            getSystemService(KeyguardManager::class.java).isKeyguardLocked
        ) {
            model.sessions.leftAlone()
            return covered()
        }
        if (PauseActivity.visible || leavingInside) return covered()

        val now = SystemClock.elapsedRealtime()
        model.countUsage()
        // A call always gets through. Its end brings us back here.
        if (callScreen || calls.now()) {
            inFront()
            return false
        }
        val prompt = model.sessions.prompt(now, model.limits())
        if (prompt != null) {
            covered()
            if (prompt !is Prompt.Ask) {
                QuietService.pausePlayback(if (Site.of(prompt.pkg) != null) browser.orEmpty() else ownerOf(prompt.pkg))
                if (ended && model.prefs.value.autoClose) {
                    close(prompt.pkg)
                    return false
                }
            }
            PauseActivity.show(this, prompt)
            return false
        }
        inFront()
        val running = if (model.prefs.value.timeLine) model.sessions.running(now) else null
        if (running == null) line.hide() else line.show(running.first, running.second)
        model.sessions.nextCheck(now, model.limits())?.let { left ->
            handler.postDelayed(check, left + 20)
            if (left > WARN_FROM_MS) handler.postDelayed(warn, left - 60_000)
        }
        return true
    }

    private fun inFront() = model.onFront(model.sessions.foreground, owner = model.sessions.within ?: model.sessions.foreground)

    private fun covered(): Boolean {
        model.onFront(null, paused = true)
        return false
    }

    /** Opening it again shows the card with everything it offers. */
    private fun close(key: String) {
        notice.show(getString(R.string.closed_itself, model.catalog.value.nameFor(key)))
        if (!leaveInside(key)) goHome()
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
        line.hide()
        notice.hide()
        playback.removeCallbacksAndMessages(null)
        receiver?.let {
            unregisterReceiver(it)
            calls.stop()
        }
        receiver = null
    }

    companion object {
        private var current: PlainService? = null

        /** Short videos or a website inside the app in front began or ended. */
        fun lookAgain() {
            current?.lookAgain()
        }

        fun sessionChanged() {
            current?.evaluate()
        }

        /** Short sessions end without a warning. */
        private const val WARN_FROM_MS = 100_000L

        val isRunning: Boolean get() = current != null

        /** Whether a player of [pkg] is out of time: the app itself, or the website or short videos it was last showing. */
        fun isOver(pkg: String): Boolean = current?.run { model.isOver(pkg) || showed[pkg]?.let(model::isOver) == true } ?: false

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
