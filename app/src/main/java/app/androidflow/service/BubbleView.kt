package app.androidflow.service

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import kotlin.math.hypot
import kotlin.math.max

/** The round mic bubble. The view is larger than the disc so the level ring and countdown have room. */
class BubbleView(context: Context, discPx: Int) : View(context) {
    enum class Mode { IDLE, RECORDING, PROCESSING, DONE }

    interface Callbacks {
        fun onDown() {}
        fun onTap()
        fun onShortTap()
        fun onHoldStart()
        fun onHoldEnd()
        fun onLongPress()
        fun onDrag(dx: Float, dy: Float)
        fun onDragEnd()
    }

    var callbacks: Callbacks? = null
    var holdToTalk = false
    val discPx: Int = discPx
    val viewPx: Int = (discPx * 1.6f).toInt()

    private var mode = Mode.IDLE
    private var level = 0f
    private var seconds = 0f
    private var countdown: Int? = null
    private var spin = 0f
    private var spinner: ValueAnimator? = null

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val glyph = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Overlays.TEAL }
    private val glyphStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Overlays.TEAL; style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt(); textAlign = Paint.Align.CENTER; isFakeBoldText = true }
    private val oval = RectF()
    private val check = Path()

    private val handler = Handler(Looper.getMainLooper())
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var dragging = false
    private var holdFired = false
    private var longFired = false
    private val holdRunnable = Runnable {
        if (holdToTalk) { holdFired = true; callbacks?.onHoldStart() }
        else { longFired = true; performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS); callbacks?.onLongPress() }
    }

    init {
        contentDescription = "Dictate"
        isClickable = true
    }

    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(viewPx, viewPx)

    fun setMode(m: Mode) {
        if (mode == m) return
        mode = m
        if (m != Mode.RECORDING) { level = 0f; countdown = null }
        updateSpinner()
        invalidate()
    }

    fun setRecording(level: Float, seconds: Float, countdown: Int?) {
        mode = Mode.RECORDING
        this.level = level; this.seconds = seconds; this.countdown = countdown
        updateSpinner()
        invalidate()
    }

    private fun updateSpinner() {
        if (mode == Mode.PROCESSING && ValueAnimator.areAnimatorsEnabled()) {
            if (spinner == null) spinner = ValueAnimator.ofFloat(0f, 360f).apply {
                duration = 900; repeatCount = ValueAnimator.INFINITE
                interpolator = android.view.animation.LinearInterpolator()
                addUpdateListener { spin = it.animatedValue as Float; invalidate() }
                start()
            }
        } else { spinner?.cancel(); spinner = null }
    }

    override fun onDetachedFromWindow() {
        spinner?.cancel(); spinner = null
        handler.removeCallbacks(holdRunnable)
        super.onDetachedFromWindow()
    }

    override fun onDraw(c: Canvas) {
        val cx = width / 2f; val cy = height / 2f
        val r = discPx / 2f
        when (mode) {
            Mode.RECORDING -> {
                fill.color = Overlays.RED and 0x00FFFFFF or 0x55000000
                c.drawCircle(cx, cy, r * (1.05f + 0.45f * level), fill)
                fill.color = Overlays.RED
            }
            else -> fill.color = Overlays.NAVY
        }
        c.drawCircle(cx, cy, r, fill)

        val cd = countdown
        if (mode == Mode.RECORDING && cd != null) {
            stroke.color = 0xFFFFFFFF.toInt(); stroke.strokeWidth = r * 0.12f
            oval.set(cx - r * 1.12f, cy - r * 1.12f, cx + r * 1.12f, cy + r * 1.12f)
            c.drawArc(oval, -90f, 360f * (cd / RecordingLimit.COUNTDOWN_SECONDS.toFloat()).coerceIn(0f, 1f), false, stroke)
        }
        when (mode) {
            Mode.PROCESSING -> {
                stroke.color = Overlays.TEAL; stroke.strokeWidth = r * 0.16f
                oval.set(cx - r * 0.5f, cy - r * 0.5f, cx + r * 0.5f, cy + r * 0.5f)
                c.drawArc(oval, spin, 250f, false, stroke)
            }
            Mode.DONE -> {
                stroke.color = Overlays.TEAL; stroke.strokeWidth = r * 0.16f
                check.reset()
                check.moveTo(cx - r * 0.38f, cy + r * 0.02f); check.lineTo(cx - r * 0.1f, cy + r * 0.3f); check.lineTo(cx + r * 0.4f, cy - r * 0.28f)
                c.drawPath(check, stroke)
            }
            Mode.RECORDING -> {
                drawMic(c, cx, cy - r * 0.2f, r * 0.75f, Color_WHITE)
                label.textSize = r * 0.38f
                val t = if (cd != null) "${cd}s" else "${seconds.toInt()}s"
                c.drawText(t, cx, cy + r * 0.62f, label)
            }
            Mode.IDLE -> drawMic(c, cx, cy, r, Overlays.TEAL)
        }
    }

    private val Color_WHITE = 0xFFFFFFFF.toInt()

    private fun drawMic(c: Canvas, cx: Float, cy: Float, r: Float, color: Int) {
        glyph.color = color; glyphStroke.color = color; glyphStroke.strokeWidth = r * 0.09f
        val w = r * 0.17f; val top = cy - r * 0.5f; val bottom = cy + r * 0.1f
        oval.set(cx - w, top, cx + w, bottom)
        c.drawRoundRect(oval, w, w, glyph)
        oval.set(cx - r * 0.3f, cy - r * 0.22f, cx + r * 0.3f, cy + r * 0.3f)
        c.drawArc(oval, 0f, 180f, false, glyphStroke)
        c.drawLine(cx, cy + r * 0.3f, cx, cy + r * 0.5f, glyphStroke)
        c.drawLine(cx - r * 0.16f, cy + r * 0.5f, cx + r * 0.16f, cy + r * 0.5f, glyphStroke)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = e.rawX; downY = e.rawY
                dragging = false; holdFired = false; longFired = false
                callbacks?.onDown()
                handler.postDelayed(holdRunnable, if (holdToTalk) 220L else ViewConfiguration.getLongPressTimeout().toLong())
            }
            MotionEvent.ACTION_MOVE -> {
                if (!dragging && !holdFired && hypot(e.rawX - downX, e.rawY - downY) > max(slop, 8)) {
                    dragging = true
                    handler.removeCallbacks(holdRunnable)
                }
                if (dragging) callbacks?.onDrag(e.rawX - downX, e.rawY - downY)
            }
            MotionEvent.ACTION_UP -> {
                handler.removeCallbacks(holdRunnable)
                when {
                    dragging -> callbacks?.onDragEnd()
                    holdFired -> callbacks?.onHoldEnd()
                    longFired -> Unit
                    holdToTalk -> callbacks?.onShortTap()
                    else -> { performClick(); callbacks?.onTap() }
                }
            }
            MotionEvent.ACTION_CANCEL -> {
                handler.removeCallbacks(holdRunnable)
                if (dragging) callbacks?.onDragEnd() else if (holdFired) callbacks?.onHoldEnd()
            }
        }
        return true
    }

    override fun performClick(): Boolean { super.performClick(); return true }
}
