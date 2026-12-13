package com.concerto.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.text.TextPaint
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * The small pictures in Preferences (theme, clip style, delete and paste behavior, stereo heights).
 * Everything is drawn with Canvas, so there are no image files. Sizes are fractions of the card,
 * so a picture looks the same on a phone and on a tablet.
 */

/** A fixed-ratio card that draws one picture. Its border lights up in the accent color when picked. */
class PreviewView(
    ctx: Context,
    private val aspect: Float,
    private val art: (Canvas, Float, Float) -> Unit
) : View(ctx) {
    var picked = false
        set(v) {
            field = v
            invalidate()
        }
    var ring = 0xFF9166FF.toInt()
        set(v) {
            field = v
            invalidate()
        }

    private val d = resources.displayMetrics.density
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val box = RectF()
    private val round = Path()

    override fun onMeasure(wSpec: Int, hSpec: Int) {
        val w = MeasureSpec.getSize(wSpec)
        setMeasuredDimension(w, (w / aspect).toInt())
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val rad = 5f * d
        box.set(0f, 0f, w, h)
        round.reset()
        round.addRoundRect(box, rad, rad, Path.Direction.CW)
        c.save()
        c.clipPath(round)
        art(c, w, h)
        c.restore()
        val sw = if (picked) 2.5f * d else 1f * d
        edge.strokeWidth = sw
        edge.color = if (picked) ring else 0xFF3B4352.toInt()
        box.set(sw / 2f, sw / 2f, w - sw / 2f, h - sw / 2f)
        c.drawRoundRect(box, rad, rad, edge)
    }
}

/** A round radio button: a light ring, with an accent colored dot inside when it is on. */
class RadioDot(ctx: Context) : View(ctx) {
    /** 0 is off and 1 is on. The filled dot grows and shrinks between the two. */
    private var t = 0f
    private var anim: android.animation.ValueAnimator? = null
    var on = false
        set(v) {
            if (field == v) return
            field = v
            anim?.cancel()
            anim = android.animation.ValueAnimator.ofFloat(t, if (v) 1f else 0f).apply {
                duration = 240
                interpolator = if (v) android.view.animation.OvershootInterpolator(2.4f) else android.view.animation.DecelerateInterpolator()
                addUpdateListener { t = it.animatedValue as Float; invalidate() }
                start()
            }
        }
    var accent = 0xFF9166FF.toInt()
        set(v) {
            field = v
            invalidate()
        }

    private val p = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onDetachedFromWindow() {
        anim?.cancel()
        super.onDetachedFromWindow()
    }

    override fun onDraw(c: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val sw = max(1.5f, width * 0.09f)
        val r = min(width, height) / 2f - sw
        p.style = Paint.Style.STROKE
        p.strokeWidth = sw
        p.color = 0xFFC8CEDA.toInt()
        c.drawCircle(cx, cy, r, p)
        if (t > 0.01f) {
            p.style = Paint.Style.FILL
            p.color = accent
            c.drawCircle(cx, cy, r * 0.58f * t, p)
        }
    }
}

/**
 * The Asymmetric stereo heights picture. With the setting on, you can drag the line between the two
 * channels up and down to try it. The position is not saved; the picture starts level each time.
 */
class StereoPreview(ctx: Context, private val colorful: () -> Boolean) : View(ctx) {
    var live = false
        set(v) {
            field = v
            invalidate()
        }

    private var split = 0.5f
    private var grab = false
    private val d = resources.displayMetrics.density
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val box = RectF()
    private val round = Path()

    override fun onMeasure(wSpec: Int, hSpec: Int) {
        val w = MeasureSpec.getSize(wSpec)
        setMeasuredDimension(w, (w / 3.5f).toInt())
    }

    private fun boundaryY(): Float {
        val hh = height * PrefArt.HEAD
        return hh + (height - hh) * split
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val rad = 5f * d
        box.set(0f, 0f, w, h)
        round.reset()
        round.addRoundRect(box, rad, rad, Path.Direction.CW)
        c.save()
        c.clipPath(round)
        PrefArt.stereo(c, w, h, colorful(), split, live, grab)
        c.restore()
        edge.strokeWidth = 1f * d
        edge.color = 0xFF3B4352.toInt()
        box.set(d / 2f, d / 2f, w - d / 2f, h - d / 2f)
        c.drawRoundRect(box, rad, rad, edge)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (!live || abs(e.y - boundaryY()) > 16f * d) return false
                grab = true
                parent?.requestDisallowInterceptTouchEvent(true)
                invalidate()
            }
            MotionEvent.ACTION_MOVE -> {
                if (!grab) return false
                val hh = height * PrefArt.HEAD
                split = ((e.y - hh) / (height - hh)).coerceIn(0.2f, 0.8f)
                invalidate()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (!grab) return false
                grab = false
                invalidate()
            }
        }
        return true
    }
}

object PrefArt {
    /** Share of a clip's height taken by its name strip. */
    const val HEAD = 0.15f

    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tp = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val r = RectF()
    private val path = Path()
    private const val WHITE = 0xFFFFFFFF.toInt()

    // ---- helpers ----
    private fun mix(a: Int, b: Int, t: Float): Int {
        val s = 1f - t
        return Color.argb(
            (Color.alpha(a) * s + Color.alpha(b) * t).toInt(),
            (Color.red(a) * s + Color.red(b) * t).toInt(),
            (Color.green(a) * s + Color.green(b) * t).toInt(),
            (Color.blue(a) * s + Color.blue(b) * t).toInt()
        )
    }

    private fun rect(c: Canvas, l: Float, t: Float, rt: Float, b: Float, color: Int, rad: Float = 0f) {
        p.style = Paint.Style.FILL
        p.color = color
        r.set(l, t, rt, b)
        if (rad > 0f) c.drawRoundRect(r, rad, rad, p) else c.drawRect(r, p)
    }

    private fun noise(i: Int): Float {
        val s = sin(i * 12.9898) * 43758.5453
        return (s - floor(s)).toFloat()
    }

    /** A struck note: a quick rise and a long fade, drawn as thin vertical bars either side of mid. */
    private fun burst(c: Canvas, x0: Float, x1: Float, mid: Float, amp: Float, color: Int, seed: Int, attack: Float = 0.06f) {
        val span = x1 - x0
        if (span <= 2f) return
        val step = max(1.6f, span / 80f)
        p.style = Paint.Style.STROKE
        p.strokeWidth = step * 0.6f
        p.color = color
        var x = x0
        var i = 0
        while (x <= x1) {
            val t = (x - x0) / span
            val env = if (t < attack) 0.45f + 0.55f * (t / attack) else exp(-(t - attack) * 4.2f)
            val a = max(amp * env * (0.5f + 0.5f * noise(i + seed)), 0.6f)
            c.drawLine(x, mid - a, x, mid + a, p)
            x += step
            i++
        }
    }

    private fun arrow(c: Canvas, x0: Float, x1: Float, y: Float, color: Int, s: Float) {
        p.style = Paint.Style.STROKE
        p.strokeWidth = s
        p.color = color
        c.drawLine(x0, y, x1, y, p)
        val dir = if (x1 > x0) -1f else 1f
        val hd = s * 3.2f
        c.drawLine(x1, y, x1 + dir * hd, y - hd, p)
        c.drawLine(x1, y, x1 + dir * hd, y + hd, p)
    }

    /** A rounded clip with a name strip and a waveform. */
    private fun clipBlock(
        c: Canvas, l: Float, t: Float, rt: Float, b: Float,
        body: Int, head: Int, wave: Int, name: String?, seed: Int, outline: Int = 0
    ) {
        val rad = (b - t) * 0.08f
        r.set(l, t, rt, b)
        path.reset()
        path.addRoundRect(r, rad, rad, Path.Direction.CW)
        c.save()
        c.clipPath(path)
        rect(c, l, t, rt, b, body)
        val hh = (b - t) * 0.17f
        rect(c, l, t, rt, t + hh, head)
        if (name != null) {
            tp.color = wave
            tp.textSize = hh * 0.72f
            tp.isFakeBoldText = true
            c.drawText(name, l + hh * 0.4f, t + hh * 0.76f, tp)
        }
        val mid = (t + hh + b) / 2f
        burst(c, l + hh * 0.3f, rt - hh * 0.3f, mid, (b - t - hh) * 0.40f, wave, seed)
        c.restore()
        if (outline != 0) {
            p.style = Paint.Style.STROKE
            p.strokeWidth = max(1f, (b - t) * 0.035f)
            p.color = outline
            r.set(l, t, rt, b)
            c.drawRoundRect(r, rad, rad, p)
        }
    }

    /** The dark track area the delete and paste pictures sit on. */
    private fun lane(c: Canvas, w: Float, h: Float) {
        rect(c, 0f, 0f, w, h, 0xFF232834.toInt())
        p.style = Paint.Style.STROKE
        p.strokeWidth = 1f
        p.color = 0xFF2C3342.toInt()
        for (i in 1 until 8) c.drawLine(w * i / 8f, 0f, w * i / 8f, h, p)
    }

    // ---- Appearance ----

    /** The Light and Dark thumbnails: a panel with three lines of text and two buttons. */
    fun theme(c: Canvas, w: Float, h: Float, dark: Boolean, accent: Int) {
        val bg = if (dark) 0xFF2E313A.toInt() else 0xFFEEEEF1.toInt()
        val panel = if (dark) 0xFF1F2128.toInt() else WHITE
        val ink = if (dark) 0xFFF1F2F6.toInt() else 0xFF17181C.toInt()
        val btn = if (dark) 0xFF4A4F5D.toInt() else 0xFFD2D4DC.toInt()
        val btnAcc = if (dark) accent else mix(accent, WHITE, 0.55f)
        rect(c, 0f, 0f, w, h, bg)
        rect(c, w * 0.10f, h * 0.12f, w * 0.90f, h * 0.62f, panel, h * 0.04f)
        val left = w * 0.16f
        val full = w * 0.68f
        val bar = h * 0.05f
        val ys = floatArrayOf(0.23f, 0.35f, 0.47f)
        val fs = floatArrayOf(0.92f, 0.66f, 0.80f)
        for (i in 0 until 3) {
            rect(c, left, h * ys[i], left + full * fs[i], h * ys[i] + bar, ink, bar / 2f)
        }
        rect(c, w * 0.10f, h * 0.72f, w * 0.48f, h * 0.90f, btn, h * 0.03f)
        rect(c, w * 0.52f, h * 0.72f, w * 0.90f, h * 0.90f, btnAcc, h * 0.03f)
    }

    /** One clip filling the card: Colorful uses a strong body color, Soft a pale one. */
    fun clipStyle(c: Canvas, w: Float, h: Float, colorful: Boolean) {
        val body = if (colorful) mix(C.ACC, WHITE, 0.55f) else 0xFFE7E9FA.toInt()
        val head = if (colorful) mix(C.ACC, WHITE, 0.30f) else 0xFFD4D7F1.toInt()
        val wave = if (colorful) 0xFF2A3050.toInt() else 0xFF5560C8.toInt()
        rect(c, 0f, 0f, w, h, body)
        val hh = h * HEAD
        rect(c, 0f, 0f, w, hh, head)
        val mid = hh + (h - hh) / 2f
        p.style = Paint.Style.STROKE
        p.strokeWidth = 1f
        p.color = mix(wave, body, 0.4f)
        c.drawLine(0f, mid, w, mid, p)
        burst(c, w * 0.10f, w * 0.90f, mid, (h - hh) * 0.42f, wave, 3, 0.07f)
    }

    /** The Quick setup preview: five tracks of clips. Colorful gives each track its own color, Soft one pale style. */
    fun clipGrid(c: Canvas, w: Float, h: Float, colorful: Boolean) {
        lane(c, w, h)
        val spans = arrayOf(
            floatArrayOf(0f, 0.52f),
            floatArrayOf(0.53f, 1f),
            floatArrayOf(0f, 0.245f, 0.25f, 0.525f, 0.53f, 0.795f),
            floatArrayOf(0f, 0.53f),
            floatArrayOf(0.53f, 1f)
        )
        val black = 0xFF000000.toInt()
        val rh = h / spans.size
        for (row in spans.indices) {
            val base = TrackColors.VALUES[row]
            val body = if (colorful) base else 0xFFE3E6F8.toInt()
            val head = if (colorful) mix(base, black, 0.08f) else 0xFFD0D4EE.toInt()
            val wave = if (colorful) mix(base, black, 0.65f) else 0xFF5560C8.toInt()
            val sp = spans[row]
            var k = 0
            while (k < sp.size) {
                clipBlock(c, w * sp[k], rh * row, w * sp[k + 1], rh * (row + 1) - 1f, body, head, wave, null, row * 5 + k)
                k += 2
            }
        }
    }

    // ---- Audio editing ----

    /** What is left after deleting the middle of a clip: a gap, or the right piece slid left. */
    fun deleteGap(c: Canvas, w: Float, h: Float, close: Boolean) {
        lane(c, w, h)
        val body = 0xFF9A90F5.toInt()
        val head = 0xFF8379EA.toInt()
        val wave = 0xFF241F52.toInt()
        val t = h * 0.20f
        val b = h * 0.78f
        val gl = w * 0.36f
        val gr = w * 0.64f
        if (!close) {
            // The ghost of what was deleted
            rect(c, gl, h * 0.10f, gr, h * 0.90f, 0x24FFFFFF)
            clipBlock(c, w * 0.06f, t, gl, b, body, head, wave, "Clip", 1)
            clipBlock(c, gr, t, w * 0.94f, b, body, head, wave, null, 7)
        } else {
            val seam = h * 0.012f
            clipBlock(c, w * 0.06f, t, gl, b, body, head, wave, "Clip", 1)
            clipBlock(c, gl + seam * 2f, t, gl + (w * 0.94f - gr), b, body, head, wave, null, 7)
            arrow(c, w * 0.88f, w * 0.68f, h * 0.90f, 0xAAFFFFFF.toInt(), max(1.5f, h * 0.025f))
        }
    }

    /** Pasting at the playhead: the new clip lies over the others, or pushes the later ones along. */
    fun paste(c: Canvas, w: Float, h: Float, push: Boolean) {
        lane(c, w, h)
        val body = 0xFFFFB07E.toInt()
        val head = 0xFFF79A5C.toInt()
        val wave = 0xFF2E1A10.toInt()
        val newBody = mix(body, WHITE, 0.25f)
        val newHead = mix(head, WHITE, 0.25f)
        val t = h * 0.22f
        val b = h * 0.80f
        val ph = w * 0.40f
        if (!push) {
            clipBlock(c, w * 0.05f, t, w * 0.60f, b, body, head, wave, "Clip 1.0", 2)
            clipBlock(c, ph, t, w * 0.95f, b, newBody, newHead, wave, "Clip 1.1", 5, WHITE)
        } else {
            val gap = w * 0.012f
            clipBlock(c, w * 0.04f, t, ph - gap, b, body, head, wave, "Clip 1.0", 2)
            clipBlock(c, ph, t, w * 0.66f, b, newBody, newHead, wave, "Clip 1.1", 5, WHITE)
            clipBlock(c, w * 0.66f + gap, t, w * 0.96f, b, body, head, wave, "Clip 1.2", 9)
            arrow(c, w * 0.70f, w * 0.90f, h * 0.91f, 0xAAFFFFFF.toInt(), max(1.5f, h * 0.025f))
        }
        // The playhead
        p.style = Paint.Style.STROKE
        p.strokeWidth = max(1.5f, h * 0.02f)
        p.color = WHITE
        c.drawLine(ph, h * 0.08f, ph, h * 0.94f, p)
    }

    /** A stereo clip with the line between the channels at [split] (0.5 is level). */
    fun stereo(c: Canvas, w: Float, h: Float, colorful: Boolean, split: Float, live: Boolean, grab: Boolean) {
        val body = if (colorful) mix(C.ACC, WHITE, 0.55f) else 0xFFE7E9FA.toInt()
        val head = if (colorful) mix(C.ACC, WHITE, 0.30f) else 0xFFD4D7F1.toInt()
        val wave = if (colorful) 0xFF2A3050.toInt() else 0xFF5560C8.toInt()
        rect(c, 0f, 0f, w, h, body)
        val top = h * HEAD
        rect(c, 0f, 0f, w, top, head)
        val boundary = top + (h - top) * split
        val m1 = (top + boundary) / 2f
        val m2 = (boundary + h) / 2f
        p.style = Paint.Style.STROKE
        p.strokeWidth = 1f
        p.color = mix(wave, body, 0.45f)
        c.drawLine(0f, m1, w, m1, p)
        c.drawLine(0f, m2, w, m2, p)
        burst(c, w * 0.06f, w * 0.94f, m1, (boundary - top) * 0.42f, wave, 3)
        burst(c, w * 0.06f, w * 0.94f, m2, (h - boundary) * 0.42f, wave, 11)
        p.style = Paint.Style.STROKE
        p.strokeWidth = if (grab) max(2f, h * 0.03f) else max(1f, h * 0.015f)
        p.color = if (live) 0xFF1B2130.toInt() else mix(wave, body, 0.55f)
        c.drawLine(0f, boundary, w, boundary, p)
        cursor(c, w * 0.42f, boundary, h * 0.30f, if (live) 1f else 0.4f)
    }

    /** The up and down arrow cursor. Dimmed when the setting is off. */
    private fun cursor(c: Canvas, cx: Float, cy: Float, size: Float, alpha: Float) {
        val half = size / 2f
        val hw = size * 0.22f
        val sh = size * 0.07f
        val hd = hw * 1.3f
        path.reset()
        path.moveTo(cx, cy - half)
        path.lineTo(cx + hw, cy - half + hd)
        path.lineTo(cx + sh, cy - half + hd)
        path.lineTo(cx + sh, cy + half - hd)
        path.lineTo(cx + hw, cy + half - hd)
        path.lineTo(cx, cy + half)
        path.lineTo(cx - hw, cy + half - hd)
        path.lineTo(cx - sh, cy + half - hd)
        path.lineTo(cx - sh, cy - half + hd)
        path.lineTo(cx - hw, cy - half + hd)
        path.close()
        val a = (255 * alpha).toInt()
        p.style = Paint.Style.FILL
        p.color = Color.argb(a, 255, 255, 255)
        c.drawPath(path, p)
        p.style = Paint.Style.STROKE
        p.strokeWidth = max(1f, size * 0.06f)
        p.color = Color.argb(a, 10, 12, 20)
        c.drawPath(path, p)
    }
}
