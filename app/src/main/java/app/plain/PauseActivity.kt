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
import androidx.compose.runtime.setValue
import app.plain.core.Prompt
import app.plain.service.PlainService
import app.plain.ui.AskTime
import app.plain.ui.PlainTheme

/** Covers a timed app that was opened from outside the launcher, or whose time is up. */
class PauseActivity : ComponentActivity() {
    private var prompt by mutableStateOf<Prompt?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val clear = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(clear, clear)
        prompt = intent.prompt() ?: return finish()
        setContent {
            val prefs by model.prefs.collectAsState()
            BackHandler { leave() }
            prompt?.let { p ->
                PlainTheme(prefs) {
                    AskTime(
                        appName = model.catalog.collectAsState().value.all.firstOrNull { it.entry.pkg == p.pkg }?.name ?: p.pkg,
                        timeUp = p is Prompt.TimeUp,
                        pauseSeconds = prefs.pauseSeconds,
                        lastMinutes = prefs.lastMinutes[p.pkg],
                        onPick = { minutes ->
                            if (p is Prompt.Ask) model.update { it.copy(lastMinutes = it.lastMinutes + (p.pkg to minutes)) }
                            model.startSession(p.pkg, minutes)
                            PlainService.sessionChanged()
                            finish()
                        },
                        onClose = ::leave,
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
        startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        finish()
    }

    companion object {
        private const val PKG = "pkg"
        private const val TIME_UP = "timeUp"

        var visible = false
            private set

        fun show(context: Context, prompt: Prompt) {
            context.startActivity(
                Intent(context, PauseActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
                    .putExtra(PKG, prompt.pkg)
                    .putExtra(TIME_UP, prompt is Prompt.TimeUp),
            )
        }

        private fun Intent.prompt(): Prompt? {
            val pkg = getStringExtra(PKG) ?: return null
            return if (getBooleanExtra(TIME_UP, false)) Prompt.TimeUp(pkg) else Prompt.Ask(pkg)
        }
    }
}
