package app.lessphone.service

import android.annotation.SuppressLint
import android.app.Notification
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.res.Resources
import android.media.RingtoneManager
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import androidx.core.app.NotificationManagerCompat
import app.lessphone.core.Note
import app.lessphone.core.Quiet
import app.lessphone.core.Verdict
import app.lessphone.core.delivering
import app.lessphone.core.judge
import app.lessphone.model
import java.time.LocalDateTime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/** A notification that is being held back, as the inbox shows it. */
class Held(val key: String, val pkg: String, val title: String, val text: String, val at: Long, val open: PendingIntent?) {
    val who: String get() = Note(pkg, title).who
}

/**
 * Holds notifications back with Android's own snooze, so they return complete and nothing is
 * copied or stored here. While holding, Android's sounds are off and this service plays them for
 * whatever may interrupt; otherwise the phone would buzz before a notification could be held.
 */
class QuietService : NotificationListenerService() {
    private var scope: CoroutineScope? = null
    private var holding = false
    private var lastDeliverySound = -DELIVERY_SOUND_GAP_MS
    private var lastSound = -SOUND_GAP_MS

    private val mainHandler = Handler(Looper.getMainLooper())
    private val players = mutableMapOf<MediaController, MediaController.Callback>()
    private val playersChanged = MediaSessionManager.OnActiveSessionsChangedListener { watch(it.orEmpty()) }

    /** An app that is out of time must not be started again from its floating player. */
    private fun watch(now: List<MediaController>) {
        unwatch()
        for (player in now) {
            val callback = object : MediaController.Callback() {
                override fun onPlaybackStateChanged(state: PlaybackState?) = stopIfOver(player, state)
            }
            players[player] = callback
            attempt {
                player.registerCallback(callback, mainHandler)
                stopIfOver(player, player.playbackState)
            }
        }
    }

    private fun unwatch() {
        players.forEach { (player, callback) -> attempt { player.unregisterCallback(callback) } }
        players.clear()
    }

    private fun stopIfOver(player: MediaController, state: PlaybackState?) {
        // Without the other service nobody could be asked for more time.
        if (state?.state == PlaybackState.STATE_PLAYING && LessPhoneService.isOver(player.packageName)) {
            attempt { player.transportControls.pause() }
        }
    }

    override fun onListenerConnected() {
        current = this
        attempt {
            val manager = getSystemService(MediaSessionManager::class.java)
            val me = ComponentName(this, QuietService::class.java)
            manager.removeOnActiveSessionsChangedListener(playersChanged)
            manager.addOnActiveSessionsChangedListener(playersChanged, me, mainHandler)
            watch(manager.getActiveSessions(me))
        }
        scope?.cancel()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate).also {
            it.launch {
                model.prefs.map { p -> p.quiet.on }
                    .distinctUntilChanged().collect(::hold)
            }
            it.launch { model.prefs.map { p -> p.dots }.distinctUntilChanged().collect { recountDots() } }
            it.launch {
                model.prefs.map { p -> p.quiet }.distinctUntilChanged().collect { release() }
            }
        }
    }

    override fun onListenerDisconnected() {
        tearDown()
    }

    override fun onDestroy() {
        tearDown()
        super.onDestroy()
    }

    private fun tearDown() {
        scope?.cancel()
        scope = null
        holding = false
        attempt { getSystemService(MediaSessionManager::class.java).removeOnActiveSessionsChangedListener(playersChanged) }
        unwatch()
        seen.clear()
        if (current === this) current = null
        waiting.clear()
        model.waiting.value = emptySet()
    }

    /** The hint ends by itself if this service stops, so the phone can never be left silent. */
    private fun hold(on: Boolean) {
        holding = on
        attempt { requestListenerHints(if (on) HINT_HOST_DISABLE_NOTIFICATION_EFFECTS else 0) }
        // What is already in the shade was seen; only new arrivals are held or heard.
        if (on) attempt { activeNotifications.orEmpty().forEach { remember(it.key) } }
    }

    /** Gives back what the current choices would no longer hold, drops newly silenced apps, and reschedules earlier times. */
    private fun release() = attempt {
        val now = LocalDateTime.now()
        val mine = snoozedNotifications.orEmpty().filter { it.key.hashCode() in model.held }
        val kept = HashSet<Int>()
        mine.forEach { sbn ->
            when (val v = verdict(sbn, model.prefs.value.quiet, now)) {
                Verdict.Pass -> {
                    kept.add(sbn.key.hashCode())
                    snoozeNotification(sbn.key, RELEASE_MS)
                }
                Verdict.Drop -> cancelNotification(sbn.key)
                is Verdict.Hold -> {
                    kept.add(sbn.key.hashCode())
                    snoozeNotification(sbn.key, v.ms)
                }
            }
        }
        model.held = kept
    }

    override fun onNotificationPosted(sbn: StatusBarNotification, ranking: RankingMap) {
        val keyHash = sbn.key.hashCode()
        val wasHeld = keyHash in model.held
        model.held -= keyHash
        if (!holding || sbn.packageName == packageName) {
            countDot(sbn)
            return
        }
        val quiet = model.prefs.value.quiet
        val now = LocalDateTime.now()
        when (val verdict = verdict(sbn, quiet, now)) {
            Verdict.Pass -> {
                countDot(sbn)
                val summary = sbn.isGroupSummary()
                if (!summary || sbn.notification.groupAlertBehavior == Notification.GROUP_ALERT_SUMMARY) {
                    alert(sbn, ranking, wasHeld && quiet.on && delivering(quiet.times, now))
                }
            }
            Verdict.Drop -> attempt { cancelNotification(sbn.key) }
            is Verdict.Hold -> attempt {
                snoozeNotification(sbn.key, verdict.ms)
                model.held += keyHash
            }
        }
        // Updates of something already in the shade are not news.
        remember(sbn.key)
    }

    /** The phone app and its like cannot be chosen in settings, so they never wait: not every maker marks a missed call as one. */
    internal fun verdict(sbn: StatusBarNotification, quiet: Quiet, now: LocalDateTime): Verdict =
        if (sbn.packageName in model.exempt) Verdict.Pass else judge(note(sbn), quiet, now)

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        seen.remove(sbn.key)
        if (waiting.remove(sbn.key) != null) showDots()
    }

    private val seen = LinkedHashSet<String>()

    private fun remember(key: String) {
        seen.add(key)
        if (seen.size > 200) seen.remove(seen.first())
    }

    /** Sound and vibration as the channel wants them, since Android's own are off while holding. */
    @SuppressLint("MissingPermission")
    private fun alert(sbn: StatusBarNotification, map: RankingMap, delivery: Boolean) {
        val update = sbn.key in seen
        if (update && sbn.notification.flags and Notification.FLAG_ONLY_ALERT_ONCE != 0) return
        if (sbn.isOngoing && update) return
        if (sbn.notification.isMarkedSilent()) return
        if (!sbn.isGroupSummary() && sbn.notification.group != null && sbn.notification.groupAlertBehavior == Notification.GROUP_ALERT_SUMMARY) return
        val ranking = Ranking()
        if (!map.getRanking(sbn.key, ranking) || !ranking.matchesInterruptionFilter()) return
        val channel = ranking.channel ?: return
        if (channel.importance < android.app.NotificationManager.IMPORTANCE_DEFAULT) return
        // Calls keep ringing through Android itself.
        if (channel.audioAttributes?.usage == android.media.AudioAttributes.USAGE_NOTIFICATION_RINGTONE) return
        val audio = getSystemService(android.media.AudioManager::class.java)
        // Like Android itself: nothing on top of a call, in the phone app or any other.
        if (audio.mode != android.media.AudioManager.MODE_NORMAL) return
        val time = SystemClock.elapsedRealtime()
        if (delivery) {
            // One sound for the whole delivery.
            if (time - lastDeliverySound < DELIVERY_SOUND_GAP_MS) return
            lastDeliverySound = time
        }
        // Several at once, such as every message of a chat, are one sound.
        if (time - lastSound < SOUND_GAP_MS) return
        lastSound = time
        attempt {
            if (audio.ringerMode == android.media.AudioManager.RINGER_MODE_NORMAL) channel.sound?.let { uri ->
                RingtoneManager.getRingtone(this, uri)?.apply {
                    channel.audioAttributes?.let { audioAttributes = it }
                    play()
                }
            }
            if (audio.ringerMode != android.media.AudioManager.RINGER_MODE_SILENT && channel.shouldVibrate()) {
                buzz(
                    channel.vibrationPattern?.takeIf { it.isNotEmpty() }?.let { VibrationEffect.createWaveform(it, -1) }
                        ?: VibrationEffect.createWaveform(longArrayOf(0, 180, 120, 180), -1),
                )
            }
        }
    }

    /** Says that this is for a notification: Android ignores others from the background, and the user sets their strength apart. */
    @SuppressLint("MissingPermission")
    private fun buzz(effect: VibrationEffect) {
        val vibrator = getSystemService(Vibrator::class.java) ?: return
        if (Build.VERSION.SDK_INT >= 33) vibrator.vibrate(effect, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_NOTIFICATION))
        else @Suppress("DEPRECATION") vibrator.vibrate(
            effect, android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_NOTIFICATION).build(),
        )
    }

    /**
     * The app behind each notification that earns a dot, by key. Kept up to date one at a time: asking
     * Android for all of them copies every text and picture, and a download posts several a second.
     */
    private val waiting = HashMap<String, String>()

    private fun recountDots() {
        waiting.clear()
        if (model.prefs.value.dots) attempt {
            activeNotifications.orEmpty().filter { it.earnsDot() }.forEach { waiting[it.key] = it.packageName }
        }
        showDots()
    }

    private fun countDot(sbn: StatusBarNotification) {
        if (!model.prefs.value.dots) return
        if (sbn.earnsDot()) waiting[sbn.key] = sbn.packageName else waiting.remove(sbn.key)
        showDots()
    }

    private fun showDots() { model.waiting.value = waiting.values.toSet() }

    private fun held(): List<Held> = try {
        snoozedNotifications.orEmpty()
            .filter { !it.isGroupSummary() && it.key.hashCode() in model.held }
            .distinctBy { it.key }
            .sortedByDescending { it.postTime }
            .map {
                val note = note(it)
                Held(it.key, it.packageName, note.title, note.text, it.postTime, it.notification.contentIntent)
            }
    } catch (e: RuntimeException) {
        Log.w("LessPhone", "Could not read held notifications", e)
        emptyList()
    }

    /** Android can drop the connection at any moment; that must not take the home screen with it. */
    private inline fun attempt(block: () -> Unit) {
        try {
            block()
        } catch (e: RuntimeException) {
            Log.w("LessPhone", "Notification access failed", e)
        }
    }

    companion object {
        private const val RELEASE_MS = 500L

        private const val DELIVERY_SOUND_GAP_MS = 5 * 60_000L
        private const val SOUND_GAP_MS = 1_000L

        /** Android's own mark, not public yet, and the group that androidx puts silent notifications in. */
        private const val FLAG_SILENT = 1 shl 17
        private const val SILENT_GROUP = "silent"

        internal fun Notification.isMarkedSilent() = flags and FLAG_SILENT != 0 ||
            (group == SILENT_GROUP && groupAlertBehavior == Notification.GROUP_ALERT_SUMMARY)
        private var current: QuietService? = null

        val isConnected: Boolean get() = current != null

        /** Every player that is out of time, including one that is only loading. */
        fun stopPlayback() {
            val service = current ?: return
            service.players.keys.toList().forEach { player ->
                service.attempt {
                    if (player.playbackState?.state !in idle && LessPhoneService.isOver(player.packageName)) {
                        player.transportControls.pause()
                    }
                }
            }
        }

        private val idle = setOf(PlaybackState.STATE_NONE, PlaybackState.STATE_STOPPED, PlaybackState.STATE_PAUSED, PlaybackState.STATE_ERROR)

        /** Only address the expired app. A global media key could pause an unrelated player. */
        fun pausePlayback(pkg: String) {
            val service = current ?: return
            service.attempt {
                val listener = ComponentName(service, QuietService::class.java)
                service.getSystemService(MediaSessionManager::class.java).getActiveSessions(listener)
                    .filter { it.packageName == pkg }
                    .forEach { it.transportControls.pause() }
            }
        }

        fun heldNow(): List<Held> = current?.held().orEmpty()

        fun dotsChanged() { current?.recountDots() }

        fun isEnabled(context: Context): Boolean =
            context.packageName in NotificationManagerCompat.getEnabledListenerPackages(context)

        /** Some phones forget to start listeners after an update; this asks again. */
        fun reconnect(context: Context) {
            if (current != null || !isEnabled(context)) return
            runCatching { requestRebind(ComponentName(context, QuietService::class.java)) }
        }

        private val urgentCategories = buildSet {
            add(Notification.CATEGORY_CALL)
            add(Notification.CATEGORY_ALARM)
            add(Notification.CATEGORY_REMINDER)
            add(Notification.CATEGORY_EVENT)
            add(Notification.CATEGORY_TRANSPORT)
            add(Notification.CATEGORY_NAVIGATION)
            add(Notification.CATEGORY_SERVICE)
            add(Notification.CATEGORY_PROGRESS)
            add(Notification.CATEGORY_SYSTEM)
            add(Notification.CATEGORY_ERROR)
            add("stopwatch")
            add("missed_call")
            add("location_sharing")
        }

        /** The words Android 15 and later put in place of a hidden sign-in code. Read each time, as they change with the language. */
        private val redactedText: String? get() = redactedId.takeIf { it != 0 }?.let(Resources.getSystem()::getString)

        @get:SuppressLint("DiscouragedApi")
        private val redactedId: Int by lazy { Resources.getSystem().getIdentifier("redacted_notification_message", "string", "android") }

        private fun StatusBarNotification.isGroupSummary() = notification.flags and Notification.FLAG_GROUP_SUMMARY != 0

        private fun StatusBarNotification.earnsDot() = isClearable && !isGroupSummary()

        /** Android 12 and older throw when an app has put something in here that only it can unpack. */
        private fun <T> Notification.extra(read: Bundle.() -> T): T? = try {
            extras.read()
        } catch (e: RuntimeException) {
            Log.w("LessPhone", "Unreadable notification", e)
            null
        }

        fun note(sbn: StatusBarNotification): Note {
            val n = sbn.notification
            val title = n.extra { getCharSequence(Notification.EXTRA_TITLE) }?.toString().orEmpty()
            val primary = n.extra { getCharSequence(Notification.EXTRA_BIG_TEXT) ?: getCharSequence(Notification.EXTRA_TEXT) }?.toString().orEmpty()
            val extraLine = n.extra {
                @Suppress("DEPRECATION")
                val latestMsg = getParcelableArray(Notification.EXTRA_MESSAGES)
                    ?.lastOrNull()?.let { (it as? Bundle)?.getCharSequence("text")?.toString() }
                val latestInbox = getCharSequenceArray(Notification.EXTRA_TEXT_LINES)?.lastOrNull()?.toString()
                latestMsg ?: latestInbox
            }.orEmpty()
            val text = when {
                primary.isEmpty() -> extraLine
                extraLine.isEmpty() || extraLine in primary -> primary
                else -> "$primary $extraLine"
            }
            return Note(
                pkg = sbn.packageName, title = title, text = text,
                urgent = !sbn.isClearable || n.category in urgentCategories || n.fullScreenIntent != null ||
                    // One that cannot be read passes; holding back something that matters would be worse.
                    n.extra { containsKey(Notification.EXTRA_MEDIA_SESSION) || getBoolean(Notification.EXTRA_SHOW_CHRONOMETER) } != false ||
                    sbn.packageName in systemSources || "cellbroadcast" in sbn.packageName,
                redacted = Build.VERSION.SDK_INT >= 35 && redactedText.let { it != null && it == primary },
                summary = sbn.isGroupSummary(),
            )
        }

        private val systemSources = setOf("android", "com.android.systemui", "com.android.phone", "com.android.server.telecom")
    }
}
