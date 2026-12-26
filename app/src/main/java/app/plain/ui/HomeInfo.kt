package app.plain.ui

import android.app.AlarmManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.text.format.DateFormat
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleStartEffect
import app.plain.core.formatDate
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Immutable
data class HomeInfo(
    val time: String,
    val date: String,
    val battery: Int,
    val alarm: String? = null,
    val weekday: String = date.substringBefore(',', ""),
    val monthDay: String = date.substringAfter(',').trim(),
)

/** Clock and battery, driven by system broadcasts and only while the screen is visible. No polling. */
@Composable
fun rememberHomeInfo(): HomeInfo {
    val context = LocalContext.current
    var info by remember { mutableStateOf(readInfo(context, context.batteryIntent())) }
    LifecycleStartEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) {
                // Comes every few seconds, mostly for a new temperature, and says nothing about the time.
                info = if (intent.action == Intent.ACTION_BATTERY_CHANGED) info.copy(battery = intent.batteryPercent() ?: info.battery)
                else readInfo(context, null, info.battery)
            }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_TIME_TICK)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
            addAction(Intent.ACTION_DATE_CHANGED)
            addAction(Intent.ACTION_BATTERY_CHANGED)
            addAction(AlarmManager.ACTION_NEXT_ALARM_CLOCK_CHANGED)
        }
        val sticky = ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        info = readInfo(context, sticky, info.battery)
        onStopOrDispose { context.unregisterReceiver(receiver) }
    }
    return info
}

private fun Context.batteryIntent(): Intent? = ContextCompat.registerReceiver(
    this, null, IntentFilter(Intent.ACTION_BATTERY_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED,
)

private fun Intent.batteryPercent(): Int? {
    val level = getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
    val scale = getIntExtra(BatteryManager.EXTRA_SCALE, -1)
    return if (level < 0 || scale <= 0) null else level * 100 / scale
}

/** Only what is coming up soon; an alarm for next week is no news. */
private fun nextAlarm(context: Context, now: Long): LocalTime? {
    val at = runCatching { context.getSystemService(AlarmManager::class.java)?.nextAlarmClock?.triggerTime }.getOrNull() ?: return null
    return if (at - now in 0..SOON_MS) Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).toLocalTime() else null
}

private const val SOON_MS = 12 * 60 * 60_000L

private fun readInfo(context: Context, batteryIntent: Intent?, fallback: Int = 100): HomeInfo {
    val locale = context.resources.configuration.locales[0]
    val today = LocalDate.now()
    val hours = if (DateFormat.is24HourFormat(context)) "H:mm" else "h:mm"
    return HomeInfo(
        time = LocalTime.now().format(DateTimeFormatter.ofPattern(hours, locale)),
        date = formatDate(today, locale, DateFormat.getBestDateTimePattern(locale, "EEEEdMMMM")),
        weekday = today.format(DateTimeFormatter.ofPattern("EEEE", locale)).replaceFirstChar { it.titlecase(locale) },
        monthDay = today.format(DateTimeFormatter.ofPattern(
            if (locale.language == "en") "d MMMM" else DateFormat.getBestDateTimePattern(locale, "dMMMM"), locale,
        )),
        battery = batteryIntent?.batteryPercent() ?: fallback,
        alarm = nextAlarm(context, System.currentTimeMillis())?.format(DateTimeFormatter.ofPattern(hours, locale)),
    )
}
