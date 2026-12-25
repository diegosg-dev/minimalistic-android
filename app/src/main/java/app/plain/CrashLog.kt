package app.plain

import android.content.Context
import android.os.Build
import java.io.File
import java.time.LocalDateTime

/** Keeps the last crash on the phone, where the user can read it and decide whether to send it. */
object CrashLog {
    private fun file(context: Context) = File(context.noBackupFilesDir, "crash.txt")

    fun install(context: Context) {
        val app = context.applicationContext
        val next = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching { file(app).writeText("${LocalDateTime.now()}\n${error.stackTraceToString().take(12_000)}") }
            next?.uncaughtException(thread, error)
        }
    }

    fun report(context: Context): String = buildString {
        appendLine("Plain ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
        appendLine("Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}), ${Build.MANUFACTURER} ${Build.MODEL}")
        appendLine()
        append(runCatching { file(context).readText() }.getOrDefault("No crash recorded."))
    }
}
