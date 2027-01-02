package app.lessphone.service

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.annotation.RequiresApi

/**
 * Whether an app is ringing or has a call going on. No limit may stand in front of that. Calls of the phone
 * itself are left out once they are answered: they have an app of their own, which always opens.
 */
fun Context.inCall(): Boolean {
    val audio = getSystemService(AudioManager::class.java)
    // Many apps play their ringtone themselves, and only say that there is a call once it is answered.
    return audio.mode == AudioManager.MODE_IN_COMMUNICATION || audio.mode == AudioManager.MODE_RINGTONE ||
        audio.activePlaybackConfigurations.any { it.audioAttributes.usage == AudioAttributes.USAGE_NOTIFICATION_RINGTONE }
}

/** Such as VoipActivityV2 or RtcCallActivity: a phone on silent shows these before anything can be heard. Not Callback. */
private val callScreen = Regex("(Call|Calling|Voip|VoIP)(?![a-z])")

fun isCallScreen(cls: String): Boolean = callScreen.containsMatchIn(cls.substringAfterLast('.'))

/** Tells when a call begins and ends, which often happens without any window opening or closing. */
class Calls(private val context: Context, private val onChange: (Boolean) -> Unit) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private val again = Runnable { look() }
    private val sounds = object : AudioManager.AudioPlaybackCallback() {
        override fun onPlaybackConfigChanged(configs: MutableList<AudioPlaybackConfiguration>?) {
            look()
        }
    }
    private val modes: Any? = if (Build.VERSION.SDK_INT >= 31) modeListener() else null
    private var on = false

    @RequiresApi(31)
    private fun modeListener() = AudioManager.OnModeChangedListener { look() }

    fun start() {
        audio.registerAudioPlaybackCallback(sounds, handler)
        if (Build.VERSION.SDK_INT >= 31) audio.addOnModeChangedListener(context.mainExecutor, modes as AudioManager.OnModeChangedListener)
        now()
        schedulePollIfNeeded()
    }

    fun stop() {
        audio.unregisterAudioPlaybackCallback(sounds)
        if (Build.VERSION.SDK_INT >= 31) audio.removeOnModeChangedListener(modes as AudioManager.OnModeChangedListener)
        handler.removeCallbacks(again)
    }

    /** Asked for right now, without being told about it again. */
    fun now(): Boolean = context.inCall().also { on = it }

    private fun schedulePollIfNeeded() {
        handler.removeCallbacks(again)
        // Before Android 12 nothing else tells that a call is over, and its sound can stop earlier.
        if (on && Build.VERSION.SDK_INT < 31) handler.postDelayed(again, 3_000)
    }

    private fun look() {
        val before = on
        if (now() != before) onChange(on)
        schedulePollIfNeeded()
    }
}
