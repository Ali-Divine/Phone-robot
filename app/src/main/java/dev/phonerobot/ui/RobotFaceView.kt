package dev.phonerobot.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import dev.phonerobot.core.MotionTarget
import java.util.Locale
import kotlin.math.abs
import kotlin.math.sin

enum class FaceVisualMode {
    ROBOT,
    MEDIA,
    TIMER,
    STOPWATCH
}

class RobotFaceView(context: Context) : View(context) {
    var target = MotionTarget(0f, 0f)
        set(value) { field = value; invalidate() }

    var mode = "Ready"
        set(value) { field = value; contentDescription = "Robot face: $value"; invalidate() }

    var visualMode: FaceVisualMode = FaceVisualMode.ROBOT
        set(value) { field = value; invalidate() }

    // Media state
    var mediaPlaying: Boolean = true
        set(value) { field = value; invalidate() }
    var mediaTitle: String = "Music Playing"
        set(value) { field = value; invalidate() }
    var mediaProgress: Float = 0.35f
        set(value) { field = value; invalidate() }

    // Timer state
    var timerRemainingSec: Int = 0
        set(value) { field = value; invalidate() }
    var timerTotalSec: Int = 0
        set(value) { field = value; invalidate() }
    var timerLabel: String = "Timer"
        set(value) { field = value; invalidate() }

    // Stopwatch state
    var stopwatchElapsedMs: Long = 0L
        set(value) { field = value; invalidate() }
    var stopwatchRunning: Boolean = false
        set(value) { field = value; invalidate() }

    // Touch event callbacks
    var onMediaPrev: (() -> Unit)? = null
    var onMediaPlayPause: (() -> Unit)? = null
    var onMediaNext: (() -> Unit)? = null
    var onTimerAddMinute: (() -> Unit)? = null
    var onTimerCancel: (() -> Unit)? = null
    var onStopwatchToggle: (() -> Unit)? = null
    var onStopwatchReset: (() -> Unit)? = null
    var onCloseVisual: (() -> Unit)? = null

    // Hit-boxes for interactive buttons
    private val buttonBoxes = mutableListOf<Pair<RectF, () -> Unit>>()

    // Paints
    private val bgPaint = Paint().apply { color = Color.rgb(9, 18, 25) }
    private val eyePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val sparklePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val subSparklePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(190, 255, 255, 255) }
    private val blushPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(90, 255, 120, 160) }
    private val mouthPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    private val buttonBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(20, 42, 54)
        style = Paint.Style.FILL
    }
    private val buttonBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(65, 160, 160)
        style = Paint.Style.STROKE
    }

    private val path = Path()

    init {
        contentDescription = "Interactive robot face"
        isClickable = true
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        removeCallbacks(null)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0 || h <= 0) return

        canvas.drawRect(0f, 0f, w, h, bgPaint)
        buttonBoxes.clear()

        when (visualMode) {
            FaceVisualMode.ROBOT -> drawCuteRobotFace(canvas, w, h)
            FaceVisualMode.MEDIA -> drawMediaControlsFace(canvas, w, h)
            FaceVisualMode.TIMER -> drawDigitalTimerFace(canvas, w, h)
            FaceVisualMode.STOPWATCH -> drawDigitalStopwatchFace(canvas, w, h)
        }

        // Keep animated effects alive
        if (isAttachedToWindow && isShown && mode != "Sleeping" && mode != "Paused") {
            val delay = when {
                visualMode == FaceVisualMode.MEDIA -> 50L
                visualMode == FaceVisualMode.STOPWATCH && stopwatchRunning -> 60L
                visualMode == FaceVisualMode.TIMER -> 200L
                mode == "Speaking" -> 70L
                else -> 100L
            }
            postInvalidateDelayed(delay)
        }
    }

    private fun drawCuteRobotFace(canvas: Canvas, w: Float, h: Float) {
        val now = SystemClock.uptimeMillis()
        val phase = now % 5000
        val blink = (phase < 140) || (mode == "Sleeping")

        val eyeColor = when (mode) {
            "Thinking" -> Color.rgb(255, 196, 90)
            "Speaking" -> Color.rgb(130, 252, 230)
            "Sleeping" -> Color.rgb(110, 170, 195)
            else -> Color.rgb(90, 238, 215)
        }
        eyePaint.color = eyeColor
        eyePaint.style = Paint.Style.FILL

        val dx = target.x * w * 0.055f
        val dy = target.y * h * 0.065f

        val eyeWidth = w * 0.16f
        val fullEyeHeight = h * 0.28f
        val eyeHeight = if (blink) h * 0.022f else fullEyeHeight
        val cornerRad = if (blink) eyeHeight / 2 else eyeWidth * 0.45f

        val eyeCenters = listOf(0.33f, 0.67f)

        for (centerFrac in eyeCenters) {
            val cx = w * centerFrac + dx
            val cy = h * 0.40f + dy

            if (mode == "Sleeping") {
                // Cute closed happy sleeping eyes: curved arc ^
                val sleepPath = Path().apply {
                    val r = eyeWidth * 0.5f
                    moveTo(cx - r, cy)
                    quadTo(cx, cy - eyeWidth * 0.45f, cx + r, cy)
                }
                mouthPaint.color = eyeColor
                mouthPaint.strokeWidth = h * 0.025f
                canvas.drawPath(sleepPath, mouthPaint)
            } else {
                // Cute glowing eye capsules
                val eyeRect = RectF(cx - eyeWidth / 2, cy - eyeHeight / 2, cx + eyeWidth / 2, cy + eyeHeight / 2)
                canvas.drawRoundRect(eyeRect, cornerRad, cornerRad, eyePaint)

                // Double kawaii catchlight sparkles inside eyes
                if (!blink) {
                    val s1 = eyeWidth * 0.22f
                    canvas.drawCircle(cx + eyeWidth * 0.18f, cy - eyeHeight * 0.22f, s1, sparklePaint)
                    val s2 = eyeWidth * 0.11f
                    canvas.drawCircle(cx - eyeWidth * 0.20f, cy + eyeHeight * 0.22f, s2, subSparklePaint)
                }
            }

            // Blushing cheeks
            val blushW = eyeWidth * 0.75f
            val blushH = h * 0.045f
            val blushY = cy + fullEyeHeight * 0.62f
            canvas.drawRoundRect(cx - blushW / 2, blushY - blushH / 2, cx + blushW / 2, blushY + blushH / 2, blushH / 2, blushH / 2, blushPaint)
        }

        // Cute smiling mouth
        mouthPaint.color = eyeColor
        mouthPaint.strokeWidth = h * 0.022f
        val mouthY = h * 0.75f
        val mouthW = w * 0.14f

        if (mode == "Speaking") {
            val mouthOpen = (h * 0.035f + h * 0.05f * abs(sin(now / 85.0)).toFloat())
            val mouthRect = RectF(w * 0.5f - mouthW / 2, mouthY - mouthOpen / 2, w * 0.5f + mouthW / 2, mouthY + mouthOpen / 2)
            eyePaint.color = eyeColor
            canvas.drawRoundRect(mouthRect, mouthW * 0.3f, mouthW * 0.3f, eyePaint)
        } else {
            path.reset()
            path.moveTo(w * 0.5f - mouthW / 2, mouthY)
            val dip = if (mode == "Sleeping") h * 0.02f else h * 0.032f
            path.quadTo(w * 0.5f, mouthY + dip, w * 0.5f + mouthW / 2, mouthY)
            canvas.drawPath(path, mouthPaint)
        }
    }

    private fun drawMediaControlsFace(canvas: Canvas, w: Float, h: Float) {
        val now = SystemClock.uptimeMillis()

        // 1. Top Track Info & Close Button
        labelPaint.color = Color.rgb(115, 232, 210)
        labelPaint.textSize = h * 0.075f
        canvas.drawText("♪  ${mediaTitle.take(24)}  ♪", w * 0.5f, h * 0.14f, labelPaint)

        // Close / Face Button (top right)
        val closeRect = RectF(w - h * 0.22f, h * 0.04f, w - h * 0.04f, h * 0.18f)
        drawButton(canvas, closeRect, "✕ Face", h * 0.045f) { onCloseVisual?.invoke() }

        // 2. Animated Progress Bar on Top
        val barMargin = w * 0.08f
        val barY = h * 0.24f
        val barH = h * 0.035f
        val barW = w - barMargin * 2

        // Background bar
        accentPaint.color = Color.rgb(25, 45, 58)
        accentPaint.style = Paint.Style.FILL
        canvas.drawRoundRect(barMargin, barY, barMargin + barW, barY + barH, barH / 2, barH / 2, accentPaint)

        // Simulated or real progress fill
        val progress = if (mediaPlaying) (0.25f + ((now % 45000L) / 45000f) * 0.65f) else mediaProgress
        val fillW = barW * progress
        accentPaint.color = Color.rgb(90, 238, 215)
        canvas.drawRoundRect(barMargin, barY, barMargin + fillW, barY + barH, barH / 2, barH / 2, accentPaint)

        // Glowing Scrubber Thumb
        sparklePaint.color = Color.WHITE
        canvas.drawCircle(barMargin + fillW, barY + barH / 2, barH * 0.9f, sparklePaint)

        // Timestamps below progress bar
        textPaint.color = Color.rgb(150, 195, 205)
        textPaint.textSize = h * 0.05f
        val elapsedSec = (progress * 210).toInt()
        val curTime = String.format(Locale.US, "%02d:%02d", elapsedSec / 60, elapsedSec % 60)
        canvas.drawText(curTime, barMargin + 10f, barY + barH + h * 0.065f, textPaint)
        canvas.drawText("03:30", w - barMargin - 10f, barY + barH + h * 0.065f, textPaint)

        // 3. Center Dancing Equalizer Waves
        val eqBars = 9
        val eqCenterY = h * 0.52f
        val eqW = w * 0.55f
        val eqStartX = (w - eqW) / 2
        val colW = eqW / eqBars

        for (i in 0 until eqBars) {
            val speed = 250.0 + i * 40.0
            val wave = if (mediaPlaying) abs(sin(now / speed + i * 0.7)).toFloat() else 0.15f
            val barHeight = h * 0.06f + h * 0.22f * wave
            val cx = eqStartX + i * colW + colW / 2
            val bRect = RectF(cx - colW * 0.32f, eqCenterY - barHeight / 2, cx + colW * 0.32f, eqCenterY + barHeight / 2)
            accentPaint.color = if (i % 2 == 0) Color.rgb(90, 238, 215) else Color.rgb(120, 252, 235)
            canvas.drawRoundRect(bRect, 8f, 8f, accentPaint)
        }

        // 4. Bottom Interactive Media Control Buttons
        val btnY = h * 0.74f
        val btnH = h * 0.20f
        val btnW = w * 0.22f
        val spacing = w * 0.04f
        val totalRowW = btnW * 3 + spacing * 2
        var curX = (w - totalRowW) / 2

        // [ ⏮ Prev ]
        val prevRect = RectF(curX, btnY, curX + btnW, btnY + btnH)
        drawButton(canvas, prevRect, "⏮", h * 0.09f) { onMediaPrev?.invoke() }
        curX += btnW + spacing

        // [ ⏯ Play / Pause ]
        val playRect = RectF(curX, btnY, curX + btnW, btnY + btnH)
        val playIcon = if (mediaPlaying) "⏸" else "▶"
        drawButton(canvas, playRect, playIcon, h * 0.09f) {
            onMediaPlayPause?.invoke()
        }
        curX += btnW + spacing

        // [ ⏭ Next ]
        val nextRect = RectF(curX, btnY, curX + btnW, btnY + btnH)
        drawButton(canvas, nextRect, "⏭", h * 0.09f) { onMediaNext?.invoke() }
    }

    private fun drawDigitalTimerFace(canvas: Canvas, w: Float, h: Float) {
        // Close button
        val closeRect = RectF(w - h * 0.22f, h * 0.04f, w - h * 0.04f, h * 0.18f)
        drawButton(canvas, closeRect, "✕ Face", h * 0.045f) { onCloseVisual?.invoke() }

        // Title
        labelPaint.color = Color.rgb(255, 196, 90)
        labelPaint.textSize = h * 0.075f
        canvas.drawText("TIMER · ${timerLabel.uppercase(Locale.ROOT)}", w * 0.5f, h * 0.16f, labelPaint)

        // Large glowing digital digits
        val m = timerRemainingSec / 60
        val s = timerRemainingSec % 60
        val timeStr = String.format(Locale.US, "%02d:%02d", m, s)
        textPaint.color = Color.rgb(90, 238, 215)
        textPaint.textSize = h * 0.32f
        canvas.drawText(timeStr, w * 0.5f, h * 0.54f, textPaint)

        // Countdown progress bar
        val barMargin = w * 0.12f
        val barY = h * 0.62f
        val barH = h * 0.035f
        val barW = w - barMargin * 2

        accentPaint.color = Color.rgb(25, 45, 58)
        canvas.drawRoundRect(barMargin, barY, barMargin + barW, barY + barH, barH / 2, barH / 2, accentPaint)

        val frac = if (timerTotalSec > 0) (timerRemainingSec.toFloat() / timerTotalSec).coerceIn(0f, 1f) else 1f
        accentPaint.color = Color.rgb(255, 196, 90)
        canvas.drawRoundRect(barMargin, barY, barMargin + barW * frac, barY + barH, barH / 2, barH / 2, accentPaint)

        // Action buttons: [+1m] and [Cancel]
        val btnY = h * 0.75f
        val btnH = h * 0.18f
        val btnW = w * 0.30f
        val spacing = w * 0.08f
        val startX = (w - (btnW * 2 + spacing)) / 2

        val addRect = RectF(startX, btnY, startX + btnW, btnY + btnH)
        drawButton(canvas, addRect, "+1 Min", h * 0.065f) { onTimerAddMinute?.invoke() }

        val cancelRect = RectF(startX + btnW + spacing, btnY, startX + btnW * 2 + spacing, btnY + btnH)
        drawButton(canvas, cancelRect, "Cancel", h * 0.065f) { onTimerCancel?.invoke() }
    }

    private fun drawDigitalStopwatchFace(canvas: Canvas, w: Float, h: Float) {
        // Close button
        val closeRect = RectF(w - h * 0.22f, h * 0.04f, w - h * 0.04f, h * 0.18f)
        drawButton(canvas, closeRect, "✕ Face", h * 0.045f) { onCloseVisual?.invoke() }

        // Title
        labelPaint.color = Color.rgb(115, 232, 210)
        labelPaint.textSize = h * 0.075f
        val statusText = if (stopwatchRunning) "STOPWATCH · RUNNING" else "STOPWATCH · PAUSED"
        canvas.drawText(statusText, w * 0.5f, h * 0.16f, labelPaint)

        // Digits
        val totalSec = stopwatchElapsedMs / 1000L
        val m = totalSec / 60
        val s = totalSec % 60
        val tenths = (stopwatchElapsedMs % 1000L) / 100
        val timeStr = String.format(Locale.US, "%02d:%02d.%d", m, s, tenths)

        textPaint.color = Color.rgb(90, 238, 215)
        textPaint.textSize = h * 0.28f
        canvas.drawText(timeStr, w * 0.5f, h * 0.52f, textPaint)

        // Action buttons: [Pause / Resume] and [Reset]
        val btnY = h * 0.72f
        val btnH = h * 0.20f
        val btnW = w * 0.34f
        val spacing = w * 0.08f
        val startX = (w - (btnW * 2 + spacing)) / 2

        val toggleLabel = if (stopwatchRunning) "Pause" else "Resume"
        val toggleRect = RectF(startX, btnY, startX + btnW, btnY + btnH)
        drawButton(canvas, toggleRect, toggleLabel, h * 0.065f) { onStopwatchToggle?.invoke() }

        val resetRect = RectF(startX + btnW + spacing, btnY, startX + btnW * 2 + spacing, btnY + btnH)
        drawButton(canvas, resetRect, "Reset", h * 0.065f) { onStopwatchReset?.invoke() }
    }

    private fun drawButton(canvas: Canvas, rect: RectF, text: String, textSize: Float, onClick: () -> Unit) {
        buttonBoxes.add(Pair(RectF(rect), onClick))
        buttonBorderPaint.strokeWidth = 3f
        canvas.drawRoundRect(rect, rect.height() * 0.3f, rect.height() * 0.3f, buttonBgPaint)
        canvas.drawRoundRect(rect, rect.height() * 0.3f, rect.height() * 0.3f, buttonBorderPaint)

        labelPaint.color = Color.rgb(230, 245, 248)
        labelPaint.textSize = textSize
        val textY = rect.centerY() - (labelPaint.descent() + labelPaint.ascent()) / 2
        canvas.drawText(text, rect.centerX(), textY, labelPaint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.action == MotionEvent.ACTION_UP) {
            val x = event.x
            val y = event.y
            for ((box, action) in buttonBoxes) {
                if (box.contains(x, y)) {
                    action.invoke()
                    invalidate()
                    return true
                }
            }
        }
        return super.onTouchEvent(event)
    }
}
