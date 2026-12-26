package app.plain

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import app.plain.core.Prompt
import app.plain.core.pastLimit
import app.plain.core.waitFor
import app.plain.service.inCall
import app.plain.service.leaveInside
import app.plain.ui.PauseScreen
import app.plain.ui.PlainTheme
import app.plain.ui.rememberHomeInfo

/** Covers a timed app that was opened from outside the launcher, or whose time is up. */
class PauseActivity : ComponentActivity() {
    private var prompt by mutableStateOf<Prompt?>(null)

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
                val use = remember(p) { model.useToday(p.pkg) }
                PlainTheme(prefs) {
                    PauseScreen(
                        info = rememberHomeInfo(),
                        appName = model.catalog.collectAsState().value.nameFor(p.pkg),
                        prompt = p,
                        waitSeconds = waitFor(p, use.extended, prefs.rules),
                        use = use,
                        lastMinutes = prefs.lastMinutes[p.pkg],
                        onPick = { seconds ->
                            if (p is Prompt.Ask) model.update { it.copy(lastMinutes = it.lastMinutes + (p.pkg to seconds / 60)) }
                            // Out of the way first, so that the service sees the app itself in front again.
                            visible = false
                            model.startSession(p.pkg, seconds, extra = p.pastLimit)
                            finish()
                        },
                        onClose = ::leave,
                        leftToday = prefs.rules.budget(p.pkg)?.let { it - use.minutes },
                        longest = prefs.friction.longest,
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        intent.prompt()?.let { prompt = it }
    }

    override fun onStart() {
        super.onStart()
        visible = true
    }

    override fun onResume() {
        super.onResume()
        visible = true
        if (inCall()) stepAside()
    }

    /** In split screen this stays resumed while the app beside it is used. */
    override fun onTopResumedActivityChanged(isTopResumedActivity: Boolean) {
        super.onTopResumedActivityChanged(isTopResumedActivity)
        visible = isTopResumedActivity
    }

    // Already here, not in onStop: that can come seconds after another app has taken the screen, and
    // until then the service would take that app for one that is still covered.
    override fun onPause() {
        visible = false
        super.onPause()
    }

    override fun onStop() {
        visible = false
        super.onStop()
        // Never linger behind other apps. The service asks again when the timed app is back in front;
        // asking from here would race with the user going home.
        if (!isChangingConfigurations) finish()
    }

    override fun onDestroy() {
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
            visible = false
            return finish()
        }
        startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        finish()
    }

    companion object {
        private const val PKG = "pkg"
        private const val KIND = "kind"
        private const val UNTIL = "until"
        private const val FAR = "far"

        /** Whether the question is in front of everything else. */
        var visible = false
            private set

        private var open: PauseActivity? = null

        /** Leads back to the app underneath, without counting as an answer. */
        fun stepAside() {
            visible = false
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
                    .putExtra(FAR, (prompt as? Prompt.Closed)?.far ?: -1L),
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
                "limit" -> Prompt.LimitUp(pkg)
                "blocked" -> Prompt.Blocked(pkg, getIntExtra(UNTIL, -1).takeIf { it >= 0 })
                "closed" -> Prompt.Closed(pkg, getIntExtra(UNTIL, -1).takeIf { it >= 0 }, getLongExtra(FAR, -1).takeIf { it >= 0 })
                else -> Prompt.Ask(pkg)
            }
        }
    }
}
