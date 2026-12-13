package com.concerto.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

class MasterStrip(ctx: Context) : View(ctx) {
    var onGain: ((Float) -> Unit)? = null
    var onGainDone: (() -> Unit)? = null
    var onMute: (() -> Unit)? = null
    var muted = false
        set(v) {
            if (field != v) { field = v; invalidate() }
        }
    private var muteDown = false

    private val d = resources.displayMetrics.density
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val box = RectF()
    private var gain = 1f
    private var dragging = false
    private var l = 0f
    private var r = 0f
    private var holdL = 0f
    private var holdR = 0f

    /** How far down the meter and fader go, in dB. Set from Preferences. */
    var dbRange = 60f
        set(v) {
            field = v
            invalidate()
        }

    fun setGain(g: Float) {
        if (dragging || g == gain) return
        gain = g
        invalidate()
    }

    fun feed(pl: Float, pr: Float) {
        l = if (pl > l) pl else l * 0.86f
        r = if (pr > r) pr else r * 0.86f
        holdL = max(holdL * 0.992f, l)
        holdR = max(holdR * 0.992f, r)
        invalidate()
    }

    fun reset() {
        if (l == 0f && r == 0f && holdL == 0f && holdR == 0f) return
        l = 0f
        r = 0f
        holdL = 0f
        holdR = 0f
        invalidate()
    }

    private fun top() = 52f * d

    private fun bottom() = height - 14f * d

    private fun level(v: Float): Float {
        if (v <= 0.001f) return 0f
        return ((20f * log10(v) + dbRange) / dbRange).coerceIn(0f, 1f)
    }

    private fun yAtLevel(f: Float) = bottom() - f * (bottom() - top())

    private fun yAtDb(db: Float) = top() + (-db / dbRange) * (bottom() - top())

    private fun gainDb(g: Float): Float = if (g <= 0.001f) -dbRange else (20f * log10(g)).coerceIn(-dbRange, 0f)

    private fun setFromY(y: Float) {
        val t = top()
        val b = bottom()
        val db = -((y - t) / (b - t)).coerceIn(0f, 1f) * dbRange
        gain = if (db <= -(dbRange - 0.5f)) 0f else 10f.pow(db / 20f)
        onGain?.invoke(gain)
        invalidate()
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (e.y < top() - 12f * d) {
                    // The speaker button at the top mutes and unmutes playback.
                    muteDown = Math.abs(e.x - 22f * d) < 18f * d && e.y < 40f * d
                    return muteDown
                }
                if (e.x > width * 0.62f || e.y < top() - 12f * d) return false
                dragging = true
                parent?.requestDisallowInterceptTouchEvent(true)
                setFromY(e.y)
            }
            MotionEvent.ACTION_MOVE -> if (dragging) setFromY(e.y)
            MotionEvent.ACTION_UP -> if (muteDown) {
                muteDown = false
                onMute?.invoke()
            } else if (dragging) {
                dragging = false
                onGainDone?.invoke()
            }
            MotionEvent.ACTION_CANCEL -> if (muteDown) muteDown = false else if (dragging) {
                dragging = false
                onGainDone?.invoke()
            }
        }
        return true
    }

    private fun bar(c: Canvas, x: Float, w: Float, v: Float, hold: Float) {
        val t = top()
        val b = bottom()
        p.style = Paint.Style.FILL
        p.color = C.LINE
        c.drawRect(x, t, x + w, b, p)
        val f = level(v)
        val gz = (dbRange - 12f) / dbRange
        val yz = (dbRange - 3f) / dbRange
        if (f > 0f) {
            p.color = 0xFF7FDCB4.toInt()
            c.drawRect(x, yAtLevel(min(f, gz)), x + w, b, p)
        }
        if (f > gz) {
            p.color = 0xFFFFCF80.toInt()
            c.drawRect(x, yAtLevel(min(f, yz)), x + w, yAtLevel(gz), p)
        }
        if (f > yz) {
            p.color = 0xFFFF4D6A.toInt()
            c.drawRect(x, yAtLevel(f), x + w, yAtLevel(yz), p)
        }
        val hf = level(hold)
        if (hf > 0.01f) {
            p.color = C.TEXT
            val hy = yAtLevel(hf)
            c.drawRect(x, hy, x + w, hy + 1.5f * d, p)
        }
    }

    private fun speaker(c: Canvas, cx: Float, cy: Float) {
        p.style = Paint.Style.FILL
        p.color = if (muted) C.DIM else C.TEXT
        path.reset()
        path.moveTo(cx - 8f * d, cy - 3f * d)
        path.lineTo(cx - 4f * d, cy - 3f * d)
        path.lineTo(cx + 1f * d, cy - 8f * d)
        path.lineTo(cx + 1f * d, cy + 8f * d)
        path.lineTo(cx - 4f * d, cy + 3f * d)
        path.lineTo(cx - 8f * d, cy + 3f * d)
        path.close()
        c.drawPath(path, p)
        p.style = Paint.Style.STROKE
        p.strokeWidth = 1.6f * d
        box.set(cx - 3f * d, cy - 4f * d, cx + 3f * d, cy + 4f * d)
        if (muted) {
            c.drawLine(cx + 4f * d, cy - 4f * d, cx + 10f * d, cy + 4f * d, p)
            c.drawLine(cx + 4f * d, cy + 4f * d, cx + 10f * d, cy - 4f * d, p)
            return
        }
        c.drawArc(box, -50f, 100f, false, p)
        box.set(cx - 6f * d, cy - 8f * d, cx + 7f * d, cy + 8f * d)
        c.drawArc(box, -50f, 100f, false, p)
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val cx = 22f * d
        p.style = Paint.Style.FILL
        p.color = C.PANEL
        c.drawRect(0f, 0f, w, height.toFloat(), p)
        p.color = C.LINE
        c.drawRect(0f, 0f, 1f * d, height.toFloat(), p)

        box.set(cx - 15f * d, 8f * d, cx + 15f * d, 36f * d)
        p.color = C.LINE
        c.drawRoundRect(box, 6f * d, 6f * d, p)
        speaker(c, cx, 22f * d)

        val bw = 5f * d
        val gap = 2f * d
        bar(c, cx - bw - gap / 2f, bw, l, holdL)
        bar(c, cx + gap / 2f, bw, r, holdR)

        p.textSize = 10f * d
        p.textAlign = Paint.Align.RIGHT
        var db = 0
        while (db >= -dbRange.toInt()) {
            val y = yAtDb(db.toFloat())
            val major = db % (if (dbRange > 60f) 12 else 6) == 0
            p.style = Paint.Style.FILL
            p.color = if (major) C.DIM else C.LINE
            c.drawRect(33f * d, y - 0.5f * d, (if (major) 39f else 36f) * d, y + 0.5f * d, p)
            if (major) {
                p.color = C.DIM
                c.drawText(db.toString(), w - 5f * d, y + 3.5f * d, p)
            }
            db -= 3
        }

        val ty = yAtDb(gainDb(gain))
        p.style = Paint.Style.FILL
        p.color = C.BG
        c.drawCircle(cx, ty, 10f * d, p)
        p.style = Paint.Style.STROKE
        p.strokeWidth = 2f * d
        p.color = if (dragging) C.ACC else C.TEXT
        c.drawCircle(cx, ty, 10f * d, p)
    }
}

/**
 * The playback level slider in the toolbar of the Full and Studio workspaces. It sets the same
 * master volume as the fader beside the meter, from 0 dB at the right down to -dbRange at the left.
 */
class LevelSlider(ctx: Context) : View(ctx) {
    var onGain: ((Float) -> Unit)? = null
    var onGainDone: (() -> Unit)? = null

    private val d = resources.displayMetrics.density
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private var gain = 1f
    private var dragging = false

    var dbRange = 60f
        set(v) {
            field = v
            invalidate()
        }

    fun setGain(g: Float) {
        if (dragging || g == gain) return
        gain = g
        invalidate()
    }

    private fun left() = 14f * d
    private fun right() = width - 14f * d
    private fun lineY() = 11f * d
    private fun xAtDb(db: Float) = left() + (1f - (-db / dbRange)) * (right() - left())
    private fun gainDb(g: Float): Float = if (g <= 0.001f) -dbRange else (20f * log10(g)).coerceIn(-dbRange, 0f)

    private fun setFromX(x: Float) {
        val f = ((x - left()) / (right() - left())).coerceIn(0f, 1f)
        val db = -(1f - f) * dbRange
        gain = if (db <= -(dbRange - 0.5f)) 0f else 10f.pow(db / 20f)
        onGain?.invoke(gain)
        invalidate()
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                dragging = true
                parent?.requestDisallowInterceptTouchEvent(true)
                setFromX(e.x)
            }
            MotionEvent.ACTION_MOVE -> if (dragging) setFromX(e.x)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (dragging) {
                dragging = false
                onGainDone?.invoke()
                invalidate()
            }
        }
        return true
    }

    override fun onDraw(c: Canvas) {
        p.style = Paint.Style.FILL
        p.color = C.DIM
        c.drawRect(left(), lineY() - d, right(), lineY() + d, p)
        p.textSize = 9f * d
        p.textAlign = Paint.Align.CENTER
        var db = 0
        while (db >= -dbRange.toInt()) {
            val x = xAtDb(db.toFloat())
            p.color = C.DIM
            c.drawRect(x - 0.5f * d, 20f * d, x + 0.5f * d, 23f * d, p)
            c.drawText(db.toString(), x, 33f * d, p)
            db -= 12
        }
        val tx = xAtDb(gainDb(gain))
        p.style = Paint.Style.FILL
        p.color = C.BG
        c.drawCircle(tx, lineY(), 7f * d, p)
        p.style = Paint.Style.STROKE
        p.strokeWidth = 2f * d
        p.color = if (dragging) C.ACC else C.TEXT
        c.drawCircle(tx, lineY(), 7f * d, p)
    }
}
