package app.plain

import android.app.Application
import android.content.Context
import android.content.res.Configuration
import app.plain.data.LauncherModel
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class PlainApp : Application() {
    lateinit var model: LauncherModel
        private set
    private lateinit var locale: Locale

    override fun onCreate() {
        super.onCreate()
        CrashLog.install(this)
        locale = resources.configuration.locales[0]
        model = LauncherModel(this, CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate))
        model.start()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        val now = newConfig.locales[0]
        if (now != locale) {
            locale = now
            model.rebuildForLocale()
        }
    }
}

val Context.model: LauncherModel get() = (applicationContext as PlainApp).model
