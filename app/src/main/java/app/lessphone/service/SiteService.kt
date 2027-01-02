package app.lessphone.service

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.provider.Browser.EXTRA_APPLICATION_ID
import android.view.accessibility.AccessibilityNodeInfo
import app.lessphone.core.Browser
import app.lessphone.core.Site
import app.lessphone.model

/**
 * Notices when a website that the user limits is open in a browser tab. It is only told about the
 * browsers in [Browser], only looks at their address bar, and forgets every address that is not one of
 * the user's own. Without a limited website it does not look at all.
 */
class SiteService : InsideService() {
    override fun onServiceConnected() {
        current = this
    }

    private var cachedPrefs: app.lessphone.core.Prefs? = null
    private var cachedLimited: Set<String> = emptySet()

    override fun watches(pkg: String?) = Browser.of(pkg) != null && limited().isNotEmpty()

    private fun limited(): Set<String> {
        val prefs = model.prefs.value
        if (prefs === cachedPrefs) return cachedLimited
        cachedPrefs = prefs
        cachedLimited = prefs.rules.limited.filterTo(HashSet()) { Site.of(it) != null }
        return cachedLimited
    }

    override fun lookInto(root: AccessibilityNodeInfo, pkg: String) {
        val browser = Browser.of(pkg) ?: return
        if (settling || (leaving && !checkingBack)) return
        fun find(view: String) = root.findAccessibilityNodeInfosByViewId("$pkg:id/$view").orEmpty().firstOrNull { it.isVisibleToUser }
        val bar = browser.bars.firstNotNullOfOrNull(::find)
        read = bar != null
        when {
            // Scrolling hides the bar while the page stays. A new tab has a search box in its place.
            bar == null -> if (find(NEW_TAB) != null) { read = true; show(pkg, null) }
            // Nothing has been opened yet by typing.
            bar.isFocused -> Unit
            else -> show(pkg, if (bar.isShowingHintText) null else Site.host(bar.text?.toString())?.let { Site.match(it, limited()) })
        }
        if (read && bar?.isFocused != true && showing[pkg] == null) wayBack = true
    }

    /** Whether the last look found out what is open. */
    private var read = false
    /** A browser that has just come back may still draw its old tab for a moment. */
    private var settling = false
    /** True only during an explicit [goBack] check while [leaving] is active. */
    private var checkingBack = false

    /** [key] was open when the browser was left. Asked about only if it still is: a link may have opened another tab. */
    private fun lookAfresh(pkg: String, key: String) {
        settling = true
        read = false
        handler.removeCallbacksAndMessages(BACK)
        handler.postAtTime({
            settling = false
            look()
            // Without an address bar in view it is still the same page, provided the site is still limited
            // and the browser is still the active window.
            val front = rootInActiveWindow?.packageName?.toString()
            if (!read && key in limited() && (front == null || front == pkg)) show(pkg, key)
        }, BACK, SystemClock.uptimeMillis() + SETTLES_MS)
    }

    private fun settled() {
        settling = false
        handler.removeCallbacksAndMessages(BACK)
    }

    private fun leaveTab(pkg: String, key: String, home: Boolean) {
        settled()
        leaving = true
        showing -= pkg
        if (!home && wayBack) handler.postDelayed({ goBack(pkg, key, BACKS) }, 400) else emptyTab(pkg, home)
    }

    /** To where the link was: another page, or the app it was in. A site can have several pages to go back through. */
    private fun goBack(pkg: String, key: String, tries: Int) {
        if (tries == 0) return emptyTab(pkg, home = false)
        val front = rootInActiveWindow?.packageName?.toString()
        // Only the browser may be sent back. LessPhone's own question can take a moment to get out of the way.
        if (front == pkg) performGlobalAction(GLOBAL_ACTION_BACK)
        else if (front != null && front != packageName) return left()
        handler.postDelayed({
            read = false
            checkingBack = true
            try {
                look()
            } finally {
                checkingBack = false
            }
            val still = rootInActiveWindow?.packageName?.toString() == pkg && (!read || showing[pkg] == key)
            if (showing[pkg] == key) showing -= pkg
            if (still || front != pkg) goBack(pkg, key, tries - 1) else left()
        }, 700)
    }

    private fun left() {
        leaving = false
        LessPhoneService.lookAgain()
    }

    /** With nothing to go back to, or the site would still be there the next time the browser is opened for something else. */
    private fun emptyTab(pkg: String, home: Boolean) {
        val emptied = runCatching {
            startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse("about:blank")).setPackage(pkg).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    // Browsers use the same tab again for the same app.
                    .putExtra(EXTRA_APPLICATION_ID, packageName),
            )
        }.isSuccess
        handler.postDelayed({
            val front = rootInActiveWindow?.packageName?.toString()
            if ((home || !emptied) && (front == null || front == pkg || front == packageName)) performGlobalAction(GLOBAL_ACTION_HOME)
            left()
        }, 700)
    }

    override fun disconnected() {
        if (current !== this) return
        current = null
        leaving = false
        settling = false
        checkingBack = false
        if (showing.isEmpty()) return
        showing.clear()
        LessPhoneService.lookAgain()
    }

    companion object {
        /** What Chrome and its relatives call the search box in the middle of a new tab. */
        private const val NEW_TAB = "search_box_text"
        private const val SETTLES_MS = 400L
        private const val BACKS = 3
        private val BACK = Any()

        /** Where Chrome and its relatives take a search from outside, over no tab at all. */
        const val SEARCH_PAGE = "org.chromium.chrome.browser.searchwidget.SearchActivity"

        private var current: SiteService? = null

        /** The limited website in the tab that was last seen in each browser. */
        private val showing = mutableMapOf<String, String>()

        var leaving = false
            private set

        /** Whether Back leads out of the website: to the app the browser was opened from, or to a page seen since. */
        private var wayBack = false

        /** [pkg] is in front again after another app, or after the home screen if not [fromApp]. */
        fun cameBack(pkg: String, fromApp: Boolean) {
            current?.settled()
            cameFrom(fromApp)
            val key = showing.remove(pkg) ?: return
            current?.lookAfresh(pkg, key)
        }

        fun cameFrom(app: Boolean) {
            wayBack = app
        }

        internal fun show(pkg: String, key: String?) {
            current?.settled()
            if (showing[pkg] == key) return
            if (key == null) showing -= pkg else showing[pkg] = key
            LessPhoneService.lookAgain()
        }

        /** Clears any cached website for [pkg] without re-entering [LessPhoneService.lookAgain]. */
        internal fun clearSilent(pkg: String) {
            current?.settled()
            showing -= pkg
        }

        /** The limited website that is open in [pkg], if any. */
        fun keyFor(pkg: String): String? {
            val key = showing[pkg] ?: return null
            val active = current?.limited()
            if (active != null && key !in active) {
                showing -= pkg
                return null
            }
            return key
        }

        /**
         * Leaves [key] in the browser it is open in: back to where it was opened from, or to an empty tab.
         * With [home] the browser is left too. False if it is not in one.
         */
        fun leave(key: String, home: Boolean): Boolean {
            val pkg = showing.entries.firstOrNull { it.value == key }?.key ?: return false
            return current?.leaveTab(pkg, key, home) != null
        }

        /** Read from system settings, because the service may be enabled but not yet connected. */
        fun isEnabled(context: Context): Boolean = current != null || context.hasAccessibility(SiteService::class.java)
    }
}
