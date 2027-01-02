package app.lessphone.service

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.os.Build
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.WindowManager.LayoutParams

/**
 * A thin line at the very top of an app that closes in on its middle as the time runs out, like the one in
 * the question before. It cannot be touched and says nothing. Android lets this service draw it without
 * another permission.
 */
class TimeLine(private val service: AccessibilityService) {
    private var view: Line? = null

    fun show(left: Long, whole: Long) {
        val line = view ?: Line(service).also { new ->
            // Some phones refuse while the screen is changing. The time counts all the same.
            runCatching { service.getSystemService(WindowManager::class.java).addView(new, place()) }.onSuccess { view = new }
        }
        line.run(left, whole)
    }

    fun hide() {
        val line = view ?: return
        view = null
        runCatching { service.getSystemService(WindowManager::class.java).removeViewImmediate(line) }
    }

    private fun place() = LayoutParams(
        LayoutParams.MATCH_PARENT, (6 * service.resources.displayMetrics.density).toInt(), LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        LayoutParams.FLAG_NOT_FOCUSABLE or LayoutParams.FLAG_NOT_TOUCHABLE or LayoutParams.FLAG_LAYOUT_IN_SCREEN or LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        PixelFormat.TRANSLUCENT,
    ).apply {
        gravity = Gravity.TOP
        title = "LessPhone time left"
        if (Build.VERSION.SDK_INT >= 30) layoutInDisplayCutoutMode = LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        else if (Build.VERSION.SDK_INT >= 28) layoutInDisplayCutoutMode = LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
    }

    private class Line(context: Context) : View(context) {
        private val dp = resources.displayMetrics.density
        // Light on a dark rim, to be seen on any app.
        private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(110, 0, 0, 0); strokeWidth = 4 * dp; strokeCap = Paint.Cap.ROUND }
        private val light = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(225, 255, 255, 255); strokeWidth = 2 * dp; strokeCap = Paint.Cap.ROUND }
        private var end = 0L
        private var whole = 1L
        private val tick = Runnable { invalidate() }

        init {
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        }

        fun run(left: Long, of: Long) {
            end = SystemClock.elapsedRealtime() + left
            whole = of.coerceAtLeast(1)
            removeCallbacks(tick)
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            removeCallbacks(tick)
            val left = end - SystemClock.elapsedRealtime()
            if (left <= 0) return
            // Clear of the rounded corners of the screen.
            val half = width * 0.28f * (left.toFloat() / whole).coerceAtMost(1f)
            val x = width / 2f
            val y = 2.5f * dp
            canvas.drawLine(x - half, y, x + half, y, rim)
            canvas.drawLine(x - half, y, x + half, y, light)
            // Only when there is something new to see: the line loses about a pixel each time.
            postDelayed(tick, (whole / 400).coerceIn(100, 5_000))
        }

        override fun onDetachedFromWindow() {
            removeCallbacks(tick)
            super.onDetachedFromWindow()
        }
    }
}
