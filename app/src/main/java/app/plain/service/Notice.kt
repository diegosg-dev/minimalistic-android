package app.plain.service

import android.accessibilityservice.AccessibilityService
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.WindowManager.LayoutParams
import android.widget.TextView
import android.widget.Toast
import app.plain.R

/**
 * A few words in the middle of the screen, gone by themselves. Android puts its own short messages at the
 * bottom and no longer lets an app move them. It cannot be touched, so what is under it stays usable.
 */
class Notice(private val service: AccessibilityService) {
    private val handler = Handler(Looper.getMainLooper())
    private val windows get() = service.getSystemService(WindowManager::class.java)
    private var view: View? = null

    fun show(text: String) {
        hide()
        val words = words(text)
        // Some phones refuse a window while the screen is changing. The message still has to arrive.
        if (runCatching { windows.addView(words, place()) }.isFailure) {
            Toast.makeText(service, text, Toast.LENGTH_SHORT).show()
            return
        }
        view = words
        words.alpha = 0f
        words.animate().alpha(1f).setDuration(180)
        handler.postDelayed({ words.animate().alpha(0f).setDuration(220) }, STAYS_MS)
        handler.postDelayed(::hide, STAYS_MS + 240)
    }

    fun hide() {
        handler.removeCallbacksAndMessages(null)
        val words = view ?: return
        view = null
        words.animate().cancel()
        runCatching { windows.removeViewImmediate(words) }
    }

    private fun words(text: String) = TextView(service).apply {
        val dp = resources.displayMetrics.density
        this.text = text
        gravity = Gravity.CENTER
        setTextColor(Color.WHITE)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
        typeface = runCatching { resources.getFont(R.font.figtree) }.getOrNull()
        // The font file starts at its thinnest.
        fontVariationSettings = "'wght' 400"
        maxWidth = (300 * dp).toInt()
        setPadding((26 * dp).toInt(), (18 * dp).toInt(), (26 * dp).toInt(), (18 * dp).toInt())
        background = GradientDrawable().apply {
            setColor(0xFF1C1C1E.toInt())
            setStroke(dp.toInt().coerceAtLeast(1), 0xFF2E2E31.toInt())
            cornerRadius = 28 * dp
        }
        // Read out loud when a screen reader is on, like the messages of Android.
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
    }

    private fun place() = LayoutParams(
        LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        LayoutParams.FLAG_NOT_FOCUSABLE or LayoutParams.FLAG_NOT_TOUCHABLE or LayoutParams.FLAG_LAYOUT_IN_SCREEN,
        PixelFormat.TRANSLUCENT,
    ).apply {
        gravity = Gravity.CENTER
        title = "Plain message"
    }

    private companion object {
        const val STAYS_MS = 2600L
    }
}
