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
import app.plain.core.waitFor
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
        setContent {
            val prefs by model.prefs.collectAsState()
            BackHandler { leave() }
            prompt?.let { p ->
                val use = remember(p) { model.usage.of(p.pkg) }
                PlainTheme(prefs) {
                    PauseScreen(
                        info = rememberHomeInfo(),
                        appName = model.catalog.collectAsState().value.forPackage(p.pkg)?.name ?: p.pkg,
                        prompt = p,
                        waitSeconds = waitFor(p, prefs.pauseSeconds, use.extended),
                        spent = remember(p) { model.spent(p.pkg) },
                        lastMinutes = prefs.lastMinutes[p.pkg],
                        onPick = { minutes ->
                            if (p is Prompt.Ask) model.update { it.copy(lastMinutes = it.lastMinutes + (p.pkg to minutes)) }
                            // Out of the way first, so that the service sees the app itself in front again.
                            visible = false
                            model.startSession(p.pkg, minutes, extra = p !is Prompt.Ask)
                            finish()
                        },
                        onClose = ::leave,
                        leftToday = prefs.budgets[p.pkg]?.let { it - use.minutes },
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

    override fun onStop() {
        visible = false
        super.onStop()
        // Never linger behind other apps. The service asks again when the timed app is back in front;
        // asking from here would race with the user going home.
        if (!isChangingConfigurations) finish()
    }

    private fun leave() {
        prompt?.let { if (it !is Prompt.TimeUp) model.declined(it.pkg) }
        startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        finish()
    }

    companion object {
        private const val PKG = "pkg"
        private const val KIND = "kind"
        private const val MODE = "mode"
        private const val UNTIL = "until"

        var visible = false
            private set

        fun show(context: Context, prompt: Prompt) {
            context.startActivity(
                Intent(context, PauseActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
                    .putExtra(PKG, prompt.pkg)
                    .putExtra(KIND, prompt.kind)
                    .apply { if (prompt is Prompt.Closed) putExtra(MODE, prompt.mode).putExtra(UNTIL, prompt.until ?: 0L) },
            )
        }

        private val Prompt.kind get() = when (this) {
            is Prompt.Ask -> "ask"
            is Prompt.TimeUp -> "timeUp"
            is Prompt.LimitUp -> "limit"
            is Prompt.Closed -> "closed"
        }

        private fun Intent.prompt(): Prompt? {
            val pkg = getStringExtra(PKG) ?: return null
            return when (getStringExtra(KIND)) {
                "timeUp" -> Prompt.TimeUp(pkg)
                "limit" -> Prompt.LimitUp(pkg)
                "closed" -> Prompt.Closed(pkg, getStringExtra(MODE).orEmpty(), getLongExtra(UNTIL, 0).takeIf { it > 0 })
                else -> Prompt.Ask(pkg)
            }
        }
    }
}
