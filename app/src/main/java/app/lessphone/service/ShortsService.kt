package app.lessphone.service

import android.content.ComponentName
import android.content.Context
import android.graphics.Rect
import android.provider.Settings
import android.view.accessibility.AccessibilityNodeInfo
import app.lessphone.core.Feed

/**
 * Notices when the short videos of a [Feed] fill the screen. A service of its own, because this one has
 * to look inside a window and [LessPhoneService] must stay unable to. It is only told about the apps in
 * [Feed], only asks whether their player is there, and never reads any text.
 */
class ShortsService : InsideService() {
    override fun onServiceConnected() {
        current = this
    }

    override fun watches(pkg: String?) = Feed.inApp(pkg) != null

    override fun lookInto(root: AccessibilityNodeInfo, pkg: String) {
        val feed = Feed.inApp(pkg) ?: return
        show(if (feed.views.any { root.hasPlayer("${feed.pkg}:id/$it") }) feed else null)
    }

    /** The player fills most of the window; a row of previews in a normal page does not. */
    private fun AccessibilityNodeInfo.hasPlayer(view: String): Boolean {
        val window = Rect().also(::getBoundsInScreen)
        if (window.width() <= 0 || window.height() <= 0) return false
        return findAccessibilityNodeInfosByViewId(view).orEmpty().any { node ->
            val bounds = Rect().also(node::getBoundsInScreen)
            node.isVisibleToUser && bounds.height() > window.height() * 0.6f && bounds.width() > window.width() * 0.8f
        }
    }

    private fun back() {
        leaving = true
        // Once LessPhone's question is out of the way, Back belongs to the app again.
        // Only act when the feed's app is actually in front (not another app or system shade).
        handler.postDelayed({
            val active = showing
            val front = rootInActiveWindow?.packageName?.toString()
            if (active != null && (front == null || front == active.pkg)) performGlobalAction(GLOBAL_ACTION_BACK)
        }, 400)
        handler.postDelayed({
            look()
            val active = showing
            val front = rootInActiveWindow?.packageName?.toString()
            if (active != null && (front == null || front == active.pkg)) {
                goHome()
                showing = null
            }
            leaving = false
            LessPhoneService.lookAgain()
        }, 1_400)
    }

    override fun disconnected() {
        if (current !== this) return
        current = null
        leaving = false
        show(null)
    }

    companion object {
        private var current: ShortsService? = null
        private var showing: Feed? = null

        /** While on the way out of the short videos, so nobody is asked about them again. */
        var leaving = false
            private set

        internal fun show(feed: Feed?) {
            if (feed == showing) return
            showing = feed
            LessPhoneService.lookAgain()
        }

        /** What time in [pkg] counts for right now: its short videos, or the app itself. */
        fun keyFor(pkg: String): String = showing?.key?.takeIf { showing?.pkg == pkg } ?: pkg

        /** Another app came to the front; whatever was playing has to be seen again to count. */
        fun clearForOther(pkg: String) {
            if (showing?.pkg != pkg) showing = null
        }

        /** Leaves the short videos but not the app they are in. False if that is not possible. */
        fun leave(): Boolean = current?.back() != null

        /** Read from system settings, because the service may be enabled but not yet connected. */
        fun isEnabled(context: Context): Boolean = current != null || context.hasAccessibility(ShortsService::class.java)
    }
}

internal fun Context.hasAccessibility(service: Class<*>): Boolean {
    if (Settings.Secure.getInt(contentResolver, Settings.Secure.ACCESSIBILITY_ENABLED, 1) == 0) return false
    val name = ComponentName(this, service)
    return Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
        .orEmpty().split(':').any { ComponentName.unflattenFromString(it) == name }
}
