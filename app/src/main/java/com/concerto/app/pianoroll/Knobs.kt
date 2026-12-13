package com.concerto.app.pianoroll

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.text.TextPaint
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * A rotary knob: dark body, a cyan arc for the value, a label underneath that turns into the value
 * while you turn it. Drag up and down. Sideways drags are left to the page so it can scroll. Move your finger
 * away to the side for fine control, double tap to reset.
 */
class Knob(
    ctx: Context,
    private val label: String,
    private val lo: Float,
    private val hi: Float,
    private val def: Float,
    private val fmt: (Float) -> String,
    private val log: Boolean = false,
    private val bipolar: Boolean = false,
    private val steps: Int = 0,
    private val dark: Boolean = false
) : View(ctx) {
    var value: Float = def
        set(v) { field = v; invalidate() }
    var onChange: ((Float) -> Unit)? = null
    var onBegin: (() -> Unit)? = null
    var onEnd: (() -> Unit)? = null

    private val d = resources.displayMetrics.density
    private val slop = ViewConfiguration.get(ctx).scaledTouchSlop
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val txt = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val arc = RectF()
    private var downX = 0f
    private var downY = 0f
    private var lastY = 0f
    private var acc = 0f
    private var dragging = false
    private var lastTap = 0L

    /** Where a playing note has this knob right now, after modulation, as a position from 0 to 1 (NaN when no note is playing). */
    private var liveN = Float.NaN

    private fun norm(v: Float): Float {
        val x = if (log) ln(v.coerceIn(lo, hi) / lo) / ln(hi / lo) else (v - lo) / (hi - lo)
        return x.coerceIn(0f, 1f)
    }

    private fun denorm(n: Float): Float {
        var v = if (log) lo * exp(n * ln(hi / lo)) else lo + (hi - lo) * n
        if (steps > 0) v = lo + Math.round((v - lo) / (hi - lo) * steps) * (hi - lo) / steps
        return v.coerceIn(lo, hi)
    }

    /** Shows the modulated value of a playing note as a moving ring and dot on the knob. Pass NaN to clear it. */
    fun setLive(v: Float) {
        val n = if (v.isNaN()) Float.NaN else norm(v)
        if (n.isNaN() && liveN.isNaN()) return
        if (!n.isNaN() && !liveN.isNaN() && abs(n - liveN) < 0.002f) return
        liveN = n
        invalidate()
    }

    override fun onMeasure(w: Int, h: Int) {
        setMeasuredDimension(resolveSize((60 * d).toInt(), w), (74 * d).toInt())
    }

    override fun onDraw(c: Canvas) {
        val cx = width / 2f
        val r = 22f * d
        val cy = 5f * d + r
        val n = norm(value)
        arc.set(cx - r + 2f * d, cy - r + 2f * d, cx + r - 2f * d, cy + r - 2f * d)
        stroke.strokeWidth = 3f * d
        stroke.color = if (dark) 0x44FFFFFF else 0x30000000
        c.drawArc(arc, 135f, 270f, false, stroke)
        stroke.color = C.BLUE
        if (bipolar) {
            val a = 135f + 270f * n
            c.drawArc(arc, min(270f, a), abs(a - 270f), false, stroke)
        } else if (n > 0.002f) c.drawArc(arc, 135f, 270f * n, false, stroke)
        if (!liveN.isNaN()) {
            // the modulation ring: from the knob's own value to where the sound is right now
            val a0 = 135f + 270f * n
            val a1 = 135f + 270f * liveN
            stroke.strokeWidth = 3f * d
            stroke.color = C.AMBER
            c.drawArc(arc, min(a0, a1), abs(a1 - a0), false, stroke)
            val ang1 = Math.toRadians(a1.toDouble())
            val ring = r - 2f * d
            fill.style = Paint.Style.FILL
            fill.color = 0xFFFFFFFF.toInt()
            c.drawCircle(cx + (cos(ang1) * ring).toFloat(), cy + (sin(ang1) * ring).toFloat(), 3.4f * d, fill)
        }
        val body = r - 6f * d
        fill.style = Paint.Style.FILL
        fill.color = 0xFF1B2027.toInt()
        c.drawCircle(cx, cy, body, fill)
        stroke.strokeWidth = 1f * d
        stroke.color = 0xFF3A4450.toInt()
        c.drawCircle(cx, cy, body, stroke)
        val ang = Math.toRadians(135.0 + 270.0 * n)
        stroke.strokeWidth = 2.4f * d
        stroke.color = 0xFFE8ECF4.toInt()
        c.drawLine(
            cx + (cos(ang) * body * 0.30).toFloat(), cy + (sin(ang) * body * 0.30).toFloat(),
            cx + (cos(ang) * body * 0.88).toFloat(), cy + (sin(ang) * body * 0.88).toFloat(), stroke
        )
        txt.textAlign = Paint.Align.CENTER
        txt.typeface = Typeface.DEFAULT_BOLD
        txt.textSize = 9.5f * d
        val shown = if (dragging) fmt(value) else label
        txt.color = if (dragging) (if (dark) C.BLUE else 0xFF06405E.toInt()) else (if (dark) 0xFFAAB4C4.toInt() else C.KNOB_TXT)
        c.drawText(shown.uppercase(), cx, cy + r + 14f * d, txt)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = e.x; downY = e.y; lastY = e.y
                dragging = false
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (!dragging) {
                    val dx = e.x - downX
                    val dy = e.y - downY
                    if (abs(dy) > slop && abs(dy) >= abs(dx)) {
                        dragging = true
                        parent?.requestDisallowInterceptTouchEvent(true)
                        onBegin?.invoke()
                        acc = norm(value)
                        lastY = e.y
                        invalidate()
                    }
                }
                if (dragging) {
                    val fine = if (abs(e.x - downX) > 40f * d) 0.2f else 1f
                    acc = (acc - (e.y - lastY) / (170f * d) * fine).coerceIn(0f, 1f)
                    lastY = e.y
                    val v = denorm(acc)
                    if (v != value) {
                        value = v
                        onChange?.invoke(v)
                    }
                }
            }
            MotionEvent.ACTION_UP -> {
                if (dragging) {
                    dragging = false
                    invalidate()
                    onEnd?.invoke()
                } else if (abs(e.x - downX) < slop && abs(e.y - downY) < slop) {
                    if (e.eventTime - lastTap < 300) {
                        onBegin?.invoke()
                        value = def
                        onChange?.invoke(def)
                        onEnd?.invoke()
                        lastTap = 0L
                    } else lastTap = e.eventTime
                }
            }
            MotionEvent.ACTION_CANCEL -> {
                if (dragging) onEnd?.invoke()
                dragging = false
                invalidate()
            }
        }
        return true
    }
}

/** A vertical level fader for the mixer. Drag up and down. */
class Fader(
    ctx: Context,
    private val label: String,
    private val def: Float,
    private val fmt: (Float) -> String
) : View(ctx) {
    var value: Float = def
        set(v) { field = v; invalidate() }
    var onChange: ((Float) -> Unit)? = null
    var onBegin: (() -> Unit)? = null
    var onEnd: (() -> Unit)? = null

    private val d = resources.displayMetrics.density
    private val slop = ViewConfiguration.get(ctx).scaledTouchSlop
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val txt = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private var downX = 0f
    private var downY = 0f
    private var lastY = 0f
    private var dragging = false
    private var lastTap = 0L

    private fun top() = 24f * d
    private fun bottom() = height - 24f * d

    override fun onMeasure(w: Int, h: Int) {
        setMeasuredDimension(resolveSize((60 * d).toInt(), w), (190 * d).toInt())
    }

    override fun onDraw(c: Canvas) {
        val cx = width / 2f
        fill.style = Paint.Style.FILL
        rect.set(cx - 3f * d, top(), cx + 3f * d, bottom())
        fill.color = 0xFF1B2027.toInt()
        c.drawRoundRect(rect, 3f * d, 3f * d, fill)
        val y = bottom() - (bottom() - top()) * value.coerceIn(0f, 1f)
        rect.set(cx - 3f * d, y, cx + 3f * d, bottom())
        fill.color = C.BLUE
        c.drawRoundRect(rect, 3f * d, 3f * d, fill)
        rect.set(cx - 15f * d, y - 7f * d, cx + 15f * d, y + 7f * d)
        fill.color = 0xFFD8DFEA.toInt()
        c.drawRoundRect(rect, 3f * d, 3f * d, fill)
        fill.color = 0xFF39434F.toInt()
        c.drawRect(cx - 12f * d, y - 0.7f * d, cx + 12f * d, y + 0.7f * d, fill)
        txt.textAlign = Paint.Align.CENTER
        txt.typeface = Typeface.DEFAULT_BOLD
        txt.textSize = 10f * d
        txt.color = if (dragging) 0xFF06405E.toInt() else C.KNOB_TXT
        c.drawText(fmt(value), cx, 15f * d, txt)
        txt.textSize = 9.5f * d
        txt.color = C.KNOB_TXT
        c.drawText(label.uppercase(), cx, height - 8f * d, txt)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = e.x; downY = e.y; lastY = e.y
                dragging = false
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (!dragging && abs(e.y - downY) > slop && abs(e.y - downY) >= abs(e.x - downX)) {
                    dragging = true
                    parent?.requestDisallowInterceptTouchEvent(true)
                    onBegin?.invoke()
                    lastY = e.y
                }
                if (dragging) {
                    val v = (value - (e.y - lastY) / max(1f, bottom() - top())).coerceIn(0f, 1f)
                    lastY = e.y
                    if (v != value) {
                        value = v
                        onChange?.invoke(v)
                    }
                }
            }
            MotionEvent.ACTION_UP -> {
                if (dragging) onEnd?.invoke()
                else if (abs(e.x - downX) < slop && abs(e.y - downY) < slop) {
                    if (e.eventTime - lastTap < 300) {
                        onBegin?.invoke()
                        value = def
                        onChange?.invoke(def)
                        onEnd?.invoke()
                        lastTap = 0L
                    } else lastTap = e.eventTime
                }
                dragging = false
                invalidate()
            }
            MotionEvent.ACTION_CANCEL -> {
                if (dragging) onEnd?.invoke()
                dragging = false
                invalidate()
            }
        }
        return true
    }
}

/** A small box for whole numbers (OCT, SEM, FIN). Tap the right half for more, the left half for less, or drag up and down. */
class NumBox(
    ctx: Context,
    private val label: String,
    private val lo: Int,
    private val hi: Int,
    private val step: Int,
    private val fmt: (Int) -> String
) : View(ctx) {
    var value: Int = 0
        set(v) { field = v; invalidate() }
    var onChange: ((Int) -> Unit)? = null
    var onBegin: (() -> Unit)? = null
    var onEnd: (() -> Unit)? = null

    private val d = resources.displayMetrics.density
    private val slop = ViewConfiguration.get(ctx).scaledTouchSlop
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val txt = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private var downX = 0f
    private var downY = 0f
    private var startV = 0
    private var dragging = false

    override fun onMeasure(w: Int, h: Int) {
        setMeasuredDimension(resolveSize((72 * d).toInt(), w), (30 * d).toInt())
    }

    override fun onDraw(c: Canvas) {
        rect.set(0f, 0f, width.toFloat(), height.toFloat())
        fill.style = Paint.Style.FILL
        fill.color = 0xFF1B2027.toInt()
        c.drawRoundRect(rect, 4f * d, 4f * d, fill)
        txt.textAlign = Paint.Align.LEFT
        txt.typeface = Typeface.DEFAULT_BOLD
        txt.textSize = 9.5f * d
        txt.color = 0xFFAAB4C4.toInt()
        c.drawText(label, 8f * d, height / 2f + 3.5f * d, txt)
        txt.textAlign = Paint.Align.RIGHT
        txt.textSize = 12.5f * d
        txt.color = 0xFFB8F26B.toInt()
        c.drawText(fmt(value), width - 8f * d, height / 2f + 4.5f * d, txt)
    }

    private fun apply(v: Int) {
        val nv = v.coerceIn(lo, hi)
        if (nv != value) {
            value = nv
            onChange?.invoke(nv)
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = e.x; downY = e.y; startV = value
                dragging = false
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (!dragging && abs(e.y - downY) > slop && abs(e.y - downY) >= abs(e.x - downX)) {
                    dragging = true
                    parent?.requestDisallowInterceptTouchEvent(true)
                    onBegin?.invoke()
                }
                if (dragging) apply(startV + Math.round((downY - e.y) / (14f * d)) * step)
            }
            MotionEvent.ACTION_UP -> {
                if (dragging) onEnd?.invoke()
                else if (abs(e.x - downX) < slop && abs(e.y - downY) < slop) {
                    onBegin?.invoke()
                    apply(value + (if (e.x > width / 2f) step else -step))
                    onEnd?.invoke()
                }
                dragging = false
            }
            MotionEvent.ACTION_CANCEL -> {
                if (dragging) onEnd?.invoke()
                dragging = false
            }
        }
        return true
    }
}

/** The small power light in a module header. Tap to switch the module on or off. */
class Led(ctx: Context) : View(ctx) {
    var on = false
        set(v) { field = v; invalidate() }
    var onToggle: ((Boolean) -> Unit)? = null

    private val d = resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()

    init {
        setOnClickListener {
            on = !on
            onToggle?.invoke(on)
        }
    }

    override fun onMeasure(w: Int, h: Int) {
        setMeasuredDimension((24 * d).toInt(), (24 * d).toInt())
    }

    override fun onDraw(c: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val s = 7f * d
        fill.style = Paint.Style.FILL
        if (on) {
            fill.color = 0x445BD13A
            c.drawCircle(cx, cy, s + 3f * d, fill)
        }
        rect.set(cx - s, cy - s, cx + s, cy + s)
        fill.color = 0xFF10151C.toInt()
        c.drawRoundRect(rect, 3f * d, 3f * d, fill)
        rect.set(cx - s + 1.8f * d, cy - s + 1.8f * d, cx + s - 1.8f * d, cy + s - 1.8f * d)
        fill.color = if (on) 0xFF5BD13A.toInt() else 0xFF3A424C.toInt()
        c.drawRoundRect(rect, 2f * d, 2f * d, fill)
    }
}
