package app.lessphone

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import app.lessphone.core.Cap
import app.lessphone.core.Prompt
import app.lessphone.core.pastLimit
import app.lessphone.core.waitFor
import app.lessphone.service.LessPhoneService
import app.lessphone.service.inCall
import app.lessphone.service.leaveInside
import app.lessphone.ui.PauseScreen
import app.lessphone.ui.LessPhoneTheme
import app.lessphone.ui.rememberHomeInfo

/** Covers a timed app that was opened from outside the launcher, or whose time is up. */
class PauseActivity : ComponentActivity() {
    private var prompt by mutableStateOf<Prompt?>(null)
    private var promptToken by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        keepUprightOnPhones()
        val clear = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(clear, clear)
        prompt = intent.prompt() ?: return finish()
        open = this
        setContent {
            val prefs by model.prefs.collectAsState()
            BackHandler { leave() }
            prompt?.let { p ->
                key(p, promptToken) {
                    val use = remember(p, promptToken) { model.useToday(p.pkg) }
                    LessPhoneTheme(prefs) {
                        PauseScreen(
                            info = rememberHomeInfo(),
                            appName = model.catalog.collectAsState().value.nameFor(p.pkg),
                            prompt = p,
                            waitSeconds = waitFor(p, use, prefs.rules),
                            use = use,
                            lastMinutes = prefs.lastMinutes[p.pkg],
                            onPick = { seconds -> accept(p, seconds) },
                            onClose = ::leave,
                            leftToday = remember(p, promptToken) { model.leftToday(p.pkg) },
                            longest = prefs.friction.longest,
                            dayStart = prefs.dayStart,
                            extensions = prefs.extensions,
                        )
                    }
                }
            }
        }
    }

    private fun accept(shown: Prompt, seconds: Int) {
        // The day or blocked hours may have changed while the question was on screen.
        model.catchUp()
        model.settleUsage()
        val now = SystemClock.elapsedRealtime()
        val current = model.promptInFront(now)
        if (current != null && current != shown) {
            prompt = current
            promptToken++
            return
        }
        if (current != null) {
            if (shown is Prompt.Ask) model.update { it.copy(lastMinutes = it.lastMinutes + (shown.pkg to seconds / 60)) }
            model.startSession(shown.pkg, seconds, extra = shown.pastLimit)
            // Keep visible while checking for a follow-up prompt (e.g., parent browser/app limit) so this singleTask activity isn't finished over it.
            val next = model.promptInFront(SystemClock.elapsedRealtime())
            if (next != null) {
                prompt = next
                promptToken++
                return
            }
        }
        // Out of the way first, so that the service sees the app itself in front again.
        if (active === this) active = null
        LessPhoneService.sessionChanged()
        finish()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        keepUprightOnPhones()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        intent.prompt()?.let {
            prompt = it
            promptToken++
        }
    }

    override fun onStart() {
        super.onStart()
        active = this
    }

    override fun onResume() {
        super.onResume()
        active = this
        if (inCall()) stepAside()
    }

    /** In split screen this stays resumed while the app beside it is used. */
    override fun onTopResumedActivityChanged(isTopResumedActivity: Boolean) {
        super.onTopResumedActivityChanged(isTopResumedActivity)
        if (isTopResumedActivity) active = this else if (active === this) active = null
    }

    // Already here, not in onStop: that can come seconds after another app has taken the screen, and
    // until then the service would take that app for one that is still covered.
    override fun onPause() {
        if (active === this) active = null
        super.onPause()
    }

    override fun onStop() {
        if (active === this) active = null
        super.onStop()
        // Never linger behind other apps. The service asks again when the timed app is back in front;
        // asking from here would race with the user going home.
        if (!isChangingConfigurations) finish()
    }

    override fun onDestroy() {
        if (active === this) active = null
        if (open === this) open = null
        super.onDestroy()
    }

    private fun leave() {
        val left = prompt
        if (isFinishing || left == null) return
        if (left !is Prompt.TimeUp) model.declined(left.pkg)
        // Leaving the short videos leads back to the app they are in. Whoever has only just come to a website goes
        // back to where the link was, or stays in the browser: it was perhaps opened for something else.
        if (leaveInside(left.pkg, home = left !is Prompt.Ask)) {
            if (active === this) active = null
            return finish()
        }
        runCatching {
            startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        finish()
    }

    companion object {
        private const val PKG = "pkg"
        private const val KIND = "kind"
        private const val UNTIL = "until"
        private const val FAR = "far"
        private const val CAP = "cap"

        private var active: PauseActivity? = null

        /** Whether the question is in front of everything else. */
        val visible: Boolean get() = active != null

        private var open: PauseActivity? = null

        /** Leads back to the app underneath, without counting as an answer. */
        fun stepAside() {
            active = null
            open?.finish()
        }

        fun show(context: Context, prompt: Prompt) {
            context.startActivity(
                Intent(context, PauseActivity::class.java)
                    // Not something the user did, or the video underneath would go on in a small window.
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION or Intent.FLAG_ACTIVITY_NO_USER_ACTION)
                    .putExtra(PKG, prompt.pkg)
                    .putExtra(KIND, prompt.kind)
                    .putExtra(UNTIL, (prompt as? Prompt.Closed)?.until ?: (prompt as? Prompt.Blocked)?.until ?: -1)
                    .putExtra(FAR, (prompt as? Prompt.Closed)?.far ?: -1L)
                    .putExtra(CAP, (prompt as? Prompt.LimitUp)?.cap?.name),
            )
        }

        private val Prompt.kind get() = when (this) {
            is Prompt.Ask -> "ask"
            is Prompt.TimeUp -> "timeUp"
            is Prompt.LimitUp -> "limit"
            is Prompt.Blocked -> "blocked"
            is Prompt.Closed -> "closed"
        }

        private fun Intent.prompt(): Prompt? {
            val pkg = getStringExtra(PKG) ?: return null
            return when (getStringExtra(KIND)) {
                "timeUp" -> Prompt.TimeUp(pkg)
                "limit" -> Prompt.LimitUp(pkg, Cap.entries.firstOrNull { it.name == getStringExtra(CAP) } ?: Cap.Time)
                "blocked" -> Prompt.Blocked(pkg, getIntExtra(UNTIL, -1).takeIf { it >= 0 })
                "closed" -> Prompt.Closed(pkg, getIntExtra(UNTIL, -1).takeIf { it >= 0 }, getLongExtra(FAR, -1).takeIf { it >= 0 })
                else -> Prompt.Ask(pkg)
            }
        }
    }
}
