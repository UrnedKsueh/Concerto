package com.concerto.app.pianoroll

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Shader
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.text.TextPaint
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

/** A rounded background with a touch ripple on top. */
fun rippleBg(color: Int, radiusPx: Float): Drawable {
    val bg = GradientDrawable().apply { setColor(color); cornerRadius = radiusPx }
    return RippleDrawable(ColorStateList.valueOf(0x44FFFFFF), bg, null)
}

private fun withAlpha(color: Int, a: Int): Int = (color and 0x00FFFFFF) or (a shl 24)

/**
 * A horizontal parameter bar. Drag sideways to change it (drag with your finger higher up for finer steps),
 * double tap to reset. A vertical drag is left to the page, so the page scrolls over the bars as usual.
 */
class Param(
    ctx: Context,
    private val label: String,
    private val lo: Float,
    private val hi: Float,
    private val def: Float,
    private val fmt: (Float) -> String,
    private val color: Int,
    private val log: Boolean = false,
    private val bipolar: Boolean = false,
    private val steps: Int = 0
) : View(ctx) {
    var value: Float = def
        set(v) { field = v; invalidate() }
    var onChange: ((Float) -> Unit)? = null
    var onBegin: (() -> Unit)? = null
    var onEnd: (() -> Unit)? = null

    /** The modulation that reaches this bar right now, as a bar position from -1 to 1 (NaN for none). It shows as a moving line. */
    private var liveV = Float.NaN

    fun setLive(v: Float) {
        if (v.isNaN() && liveV.isNaN()) return
        if (!v.isNaN() && !liveV.isNaN() && abs(v - liveV) < 0.003f) return
        liveV = v
        invalidate()
    }

    private val d = resources.displayMetrics.density
    private val slop = ViewConfiguration.get(ctx).scaledTouchSlop
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val txt = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private val clip = Path()
    private var downX = 0f
    private var downY = 0f
    private var lastX = 0f
    private var acc = 0f
    private var dragging = false
    private var lastTap = 0L

    private fun norm(v: Float): Float {
        val x = if (log) ln(v.coerceIn(lo, hi) / lo) / ln(hi / lo) else (v - lo) / (hi - lo)
        return x.coerceIn(0f, 1f)
    }

    private fun denorm(n: Float): Float {
        var v = if (log) lo * exp(n * ln(hi / lo)) else lo + (hi - lo) * n
        if (steps > 0) v = lo + Math.round((v - lo) / (hi - lo) * steps) * (hi - lo) / steps
        return v.coerceIn(lo, hi)
    }

    override fun onMeasure(w: Int, h: Int) {
        setMeasuredDimension(resolveSize((120 * d).toInt(), w), (46 * d).toInt())
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        clip.reset()
        clip.addRoundRect(RectF(0f, 0f, w.toFloat(), h.toFloat()), 8f * d, 8f * d, Path.Direction.CW)
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        rect.set(0f, 0f, w, h)
        fill.style = Paint.Style.FILL
        fill.color = C.PANEL2
        c.drawRoundRect(rect, 8f * d, 8f * d, fill)
        val n = norm(value)
        c.save()
        c.clipPath(clip)
        fill.color = withAlpha(color, 0x55)
        if (bipolar) c.drawRect(min(w * 0.5f, w * n), 0f, max(w * 0.5f, w * n), h, fill)
        else c.drawRect(0f, 0f, w * n, h, fill)
        fill.color = color
        val mx = (w * n).coerceIn(1f * d, w - 1f * d)
        c.drawRect(mx - 1f * d, 0f, mx + 1f * d, h, fill)
        if (!liveV.isNaN()) {
            val f = if (bipolar) 0.5f + 0.5f * liveV.coerceIn(-1f, 1f) else liveV.coerceIn(0f, 1f)
            val lx = (w * f).coerceIn(2f * d, w - 2f * d)
            fill.color = withAlpha(0xFFFFFFFF.toInt(), 0x55)
            c.drawRect(lx - 4f * d, 0f, lx + 4f * d, h, fill)
            fill.color = 0xFFFFFFFF.toInt()
            c.drawRect(lx - 1.5f * d, 0f, lx + 1.5f * d, h, fill)
        }
        c.restore()
        txt.textSize = 10f * d
        txt.color = C.DIM
        txt.typeface = Typeface.DEFAULT
        c.drawText(label, 10f * d, 16f * d, txt)
        txt.textSize = 13f * d
        txt.color = C.TEXT
        txt.typeface = Typeface.DEFAULT_BOLD
        c.drawText(fmt(value), 10f * d, h - 9f * d, txt)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = e.x; downY = e.y; lastX = e.x
                dragging = false
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (!dragging) {
                    val dx = e.x - downX
                    val dy = e.y - downY
                    if (abs(dx) > slop && abs(dx) > abs(dy)) {
                        dragging = true
                        parent?.requestDisallowInterceptTouchEvent(true)
                        onBegin?.invoke()
                        acc = norm(value)
                        lastX = e.x
                    }
                }
                if (dragging) {
                    val up = max(0f, downY - e.y)
                    val fine = 1f / (1f + up / (70f * d))
                    acc = (acc + (e.x - lastX) / max(1f, width.toFloat()) * fine).coerceIn(0f, 1f)
                    lastX = e.x
                    val v = denorm(acc)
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
            }
            MotionEvent.ACTION_CANCEL -> {
                if (dragging) onEnd?.invoke()
                dragging = false
            }
        }
        return true
    }
}

private fun panelBg(c: Canvas, rect: RectF, w: Float, h: Float, top: Int, bottom: Int, d: Float, p: Paint) {
    rect.set(0f, 0f, w, h)
    p.style = Paint.Style.FILL
    p.shader = LinearGradient(0f, 0f, 0f, h, top, bottom, Shader.TileMode.CLAMP)
    c.drawRoundRect(rect, 4f * d, 4f * d, p)
    p.shader = null
}

/**
 * The wavetable display: the stack of waves as a 3D view (the front one is the start of the table, the lit one is
 * where you are) and, on the right, the wave that plays right now with the warp applied. Drag sideways to move through the table.
 */
class WaveView(ctx: Context, private val hDp: Int = 104) : View(ctx) {
    var table = 0
        set(v) { field = v; invalidate() }
    var pos = 0f
        set(v) { field = v; invalidate() }
    var warp = 0
        set(v) { field = v; invalidate() }
    var warpAmt = 0f
        set(v) { field = v; invalidate() }
    var onPos: ((Float) -> Unit)? = null
    var onBegin: (() -> Unit)? = null
    var onEnd: (() -> Unit)? = null

    /** Where a playing note is in the table and how much warp it has, after modulation. livePos below 0 means no note is playing. */
    private var livePos = -1f
    private var liveWarp = 0f

    fun setLive(pos: Float, warpAmt: Float) {
        if (pos < 0f && livePos < 0f) return
        livePos = pos
        liveWarp = warpAmt
        invalidate()
    }

    private val d = resources.displayMetrics.density
    private val slop = ViewConfiguration.get(ctx).scaledTouchSlop
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeJoin = Paint.Join.ROUND }
    private val txt = android.text.TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private val path = Path()
    private var downX = 0f
    private var downY = 0f
    private var lastX = 0f
    private var dragging = false

    override fun onMeasure(w: Int, h: Int) {
        setMeasuredDimension(resolveSize((200 * d).toInt(), w), (hDp * d).toInt())
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        panelBg(c, rect, w, h, 0xFF16382A.toInt(), 0xFF0B1C15.toInt(), d, fill)
        val t = Wavetables.get(table)

        // the stack, back (end of the table) to front (start)
        val k = 12
        val amp = h * 0.15f
        val top = amp + 6f * d
        val bot = h - amp * 0.5f - 22f * d
        val shift = w * 0.05f
        val cw = w * 0.56f - shift
        val near = Math.round(pos * (k - 1))
        val pts = 72
        for (j in k - 1 downTo 0) {
            if (j == near) continue
            val base = bot - j * (bot - top) / (k - 1)
            val x0 = 10f * d + j * shift / (k - 1)
            val fp = j / (k - 1.0)
            path.reset()
            for (i in 0..pts) {
                val ph = i / pts.toDouble() * 0.9999
                val y = base - amp * Wavetables.sample(t, 2, fp, ph).toFloat()
                val x = x0 + cw * i / pts
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            line.strokeWidth = 1f * d
            line.color = withAlpha(0xFF6FD66A.toInt(), 0x66)
            c.drawPath(path, line)
        }
        run {
            val base = bot - near * (bot - top) / (k - 1)
            val x0 = 10f * d + near * shift / (k - 1)
            val fp = near / (k - 1.0)
            path.reset()
            for (i in 0..pts) {
                val ph = i / pts.toDouble() * 0.9999
                val y = base - amp * Wavetables.sample(t, 2, fp, ph).toFloat()
                val x = x0 + cw * i / pts
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            line.strokeWidth = 2f * d
            line.color = if (livePos >= 0f) withAlpha(0xFFF2F060.toInt(), 0x66) else 0xFFF2F060.toInt()
            c.drawPath(path, line)
        }
        if (livePos >= 0f) {
            // the frame the playing note is on right now, which moves as the modulation moves it
            val jf = livePos * (k - 1)
            val base = bot - jf * (bot - top) / (k - 1)
            val x0 = 10f * d + jf * shift / (k - 1)
            path.reset()
            for (i in 0..pts) {
                val ph = i / pts.toDouble() * 0.9999
                val y = base - amp * Wavetables.sample(t, 2, livePos.toDouble(), ph).toFloat()
                val x = x0 + cw * i / pts
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            line.strokeWidth = 2.5f * d
            line.color = 0xFFFFFFFF.toInt()
            c.drawPath(path, line)
        }

        // the wave that plays
        val rx0 = w * 0.62f
        val rx1 = w - 12f * d
        val cy = (h - 18f * d) / 2f + 2f * d
        val ra = (h - 26f * d) * 0.42f
        line.strokeWidth = 1f
        line.color = withAlpha(0xFFFFFFFF.toInt(), 0x22)
        c.drawLine(rx0, cy, rx1, cy, line)
        val np = 128
        val sp = if (livePos >= 0f) livePos else pos
        val sw = if (livePos >= 0f) liveWarp else warpAmt
        path.reset()
        for (i in 0..np) {
            val ph = i / np.toDouble() * 0.9999
            val pp = Warp.phase(warp, sw.toDouble(), ph, 0.0)
            var y = Wavetables.sample(t, 2, sp.toDouble(), pp)
            y = Warp.post(warp, sw.toDouble(), y, 0.0)
            val px = rx0 + (rx1 - rx0) * i / np
            val py = cy - ra * y.toFloat()
            if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
        }
        line.strokeWidth = 2f * d
        line.color = C.AMBER
        c.drawPath(path, line)
        path.lineTo(rx1, cy)
        path.lineTo(rx0, cy)
        path.close()
        fill.shader = LinearGradient(0f, cy - ra, 0f, cy + ra, 0xAA5CE23A.toInt(), 0x331E8F8A, Shader.TileMode.CLAMP)
        fill.style = Paint.Style.FILL
        c.drawPath(path, fill)
        fill.shader = null

        // caption: frame number and warp
        txt.textSize = 10f * d
        txt.color = 0xFFB9D8C4.toInt()
        txt.textAlign = Paint.Align.LEFT
        c.drawText("FRAME " + (Math.round(sp * (Wavetables.FRAMES - 1)) + 1) + " / " + Wavetables.FRAMES, 10f * d, h - 7f * d, txt)
        if (warp != 0) {
            txt.textAlign = Paint.Align.RIGHT
            c.drawText(Patch.WARPS[warp].uppercase(), w - 10f * d, h - 7f * d, txt)
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = e.x; downY = e.y; lastX = e.x
                dragging = false
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (!dragging && abs(e.x - downX) > slop && abs(e.x - downX) > abs(e.y - downY)) {
                    dragging = true
                    parent?.requestDisallowInterceptTouchEvent(true)
                    onBegin?.invoke()
                    lastX = e.x
                }
                if (dragging) {
                    val np = (pos + (e.x - lastX) / max(1f, width * 0.8f)).coerceIn(0f, 1f)
                    lastX = e.x
                    if (np != pos) {
                        pos = np
                        onPos?.invoke(np)
                    }
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (dragging) onEnd?.invoke()
                dragging = false
            }
        }
        return true
    }
}

/** The shape of an envelope, on dark navy with a grid. The sections are not to scale in time, so a very short attack stays visible. */
class EnvView(ctx: Context, private val color: Int, private val hDp: Int = 72) : View(ctx) {
    private var a = 0.01f
    private var dd = 0.2f
    private var s = 0.5f
    private var r = 0.3f
    private val d = resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeJoin = Paint.Join.ROUND }
    private val rect = RectF()
    private val path = Path()

    /** Seconds since the key went down (below 0 when no note is playing) and when the key went up (-1 while held). */
    private var liveT = -1.0
    private var liveGate = -1.0

    fun set(e: Env) {
        a = e.a; dd = e.d; s = e.s; r = e.r
        invalidate()
    }

    /** Puts the moving dot on the curve: it travels through attack, decay, sustain and, after the key is let go, release. */
    fun setLive(t: Double, gateT: Double) {
        if (t < 0.0 && liveT < 0.0) return
        liveT = t
        liveGate = gateT
        invalidate()
    }

    override fun onMeasure(w: Int, h: Int) {
        setMeasuredDimension(resolveSize((200 * d).toInt(), w), (hDp * d).toInt())
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        panelBg(c, rect, w, h, 0xFF10202E.toInt(), 0xFF0A141D.toInt(), d, fill)
        line.strokeWidth = 1f
        line.color = withAlpha(0xFFFFFFFF.toInt(), 0x14)
        for (i in 1..3) c.drawLine(w * i / 4f, 0f, w * i / 4f, h, line)
        for (i in 1..3) c.drawLine(0f, h * i / 4f, w, h * i / 4f, line)
        val wa = 0.08f + sqrt(a)
        val wd = 0.08f + sqrt(dd)
        val wh = 0.35f
        val wr = 0.08f + sqrt(r)
        val tot = wa + wd + wh + wr
        val pad = 10f * d
        val iw = w - 2 * pad
        val top = 10f * d
        val bot = h - 10f * d
        val x1 = pad + iw * wa / tot
        val x2 = x1 + iw * wd / tot
        val x3 = x2 + iw * wh / tot
        val x4 = pad + iw
        val ys = bot - (bot - top) * s.coerceIn(0f, 1f)
        path.reset()
        path.moveTo(pad, bot)
        path.lineTo(x1, top)
        path.lineTo(x2, ys)
        path.lineTo(x3, ys)
        for (j in 1..12) {
            val tt = j / 12f
            val g = (1f - tt) * (1f - tt)
            path.lineTo(x3 + (x4 - x3) * tt, bot - (bot - ys) * g)
        }
        line.strokeWidth = 2f * d
        line.color = color
        c.drawPath(path, line)
        path.lineTo(x4, bot)
        path.close()
        fill.shader = LinearGradient(0f, top, 0f, bot, withAlpha(color, 0x70), withAlpha(color, 0x10), Shader.TileMode.CLAMP)
        fill.style = Paint.Style.FILL
        c.drawPath(path, fill)
        fill.shader = null
        fill.color = 0xFFFFFFFF.toInt()
        for (px in floatArrayOf(x1, x2)) c.drawCircle(px, if (px == x1) top else ys, 3f * d, fill)

        if (liveT >= 0.0) {
            val tt = liveT
            val gT = if (liveGate < 0.0) Double.MAX_VALUE else liveGate
            val minT = 1.0 / SR
            val aa = max(minT, a.toDouble())
            val d2 = max(minT, dd.toDouble())
            val rr = max(minT, r.toDouble())
            val lvl = Synth.envShape(aa, d2, s.toDouble().coerceIn(0.0, 1.0), rr, tt, gT).toFloat().coerceIn(0f, 1f)
            val px = if (tt < gT) {
                if (tt < aa) pad + (x1 - pad) * (tt / aa).toFloat()
                else if (tt < aa + d2) x1 + (x2 - x1) * ((tt - aa) / d2).toFloat()
                else x2 + (x3 - x2) * (1.0 - exp(-(tt - aa - d2) / 0.8)).toFloat()
            } else {
                x3 + (x4 - x3) * min(1.0, (tt - gT) / rr).toFloat()
            }
            val py = bot - (bot - top) * lvl
            line.strokeWidth = 1f
            line.color = withAlpha(0xFFFFFFFF.toInt(), 0x30)
            c.drawLine(px, top, px, bot, line)
            fill.style = Paint.Style.FILL
            fill.color = withAlpha(color, 0x55)
            c.drawCircle(px, py, 9f * d, fill)
            fill.color = 0xFFFFFFFF.toInt()
            c.drawCircle(px, py, 4.5f * d, fill)
        }
    }
}

/** The frequency response of the filter, on blue. */
class FilterView(ctx: Context, private val hDp: Int = 84) : View(ctx) {
    private var type = 0
    private var cutoff = 1800f
    private var res = 0.25f
    private val d = resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeJoin = Paint.Join.ROUND }
    private val rect = RectF()
    private val path = Path()

    /** The cutoff and resonance of a playing note right now, after the envelope, LFOs and matrix (cut of 0 or less means no note). */
    private var liveCut = 0f
    private var liveRes = 0f

    fun set(type: Int, cutoff: Float, res: Float) {
        this.type = type; this.cutoff = cutoff; this.res = res
        invalidate()
    }

    fun setLive(cut: Float, res: Float) {
        if (cut <= 0f && liveCut <= 0f) return
        liveCut = cut
        liveRes = res
        invalidate()
    }

    /** Builds the response curve for a cutoff and resonance into p. */
    private fun curve(p: Path, cut: Float, resV: Float, w: Float, h: Float) {
        val k = 2.0 - 1.9 * resV.toDouble().coerceIn(0.0, 1.0)
        val fc = cut.toDouble().coerceIn(20.0, 20000.0)
        p.reset()
        val n = 120
        for (i in 0..n) {
            val f = 20.0 * 1000.0.pow(i / n.toDouble())
            val u = f / fc
            val u2 = u * u
            val den = (1 - u2) * (1 - u2) + (k * u) * (k * u)
            val m2 = when (type) {
                2 -> u2 * u2 / den
                3 -> (k * u) * (k * u) / den
                4 -> (1 - u2) * (1 - u2) / den
                else -> 1.0 / den
            }
            var db = 10.0 * log10(max(m2, 1e-9))
            if (type == 1) db *= 2.0
            val y = (h * (1.0 - (db + 36.0) / 60.0)).toFloat().coerceIn(3f * d, h - 1f * d)
            val x = w * i / n
            if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
        }
    }

    override fun onMeasure(w: Int, h: Int) {
        setMeasuredDimension(resolveSize((200 * d).toInt(), w), (hDp * d).toInt())
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        panelBg(c, rect, w, h, 0xFF123249.toInt(), 0xFF0A1B29.toInt(), d, fill)
        line.strokeWidth = 1f
        line.color = withAlpha(0xFFFFFFFF.toInt(), 0x16)
        for (f in doubleArrayOf(100.0, 1000.0, 10000.0)) {
            val x = (ln(f / 20.0) / ln(1000.0)).toFloat() * w
            c.drawLine(x, 0f, x, h, line)
        }
        val playing = liveCut > 0f
        curve(path, cutoff, res, w, h)
        line.strokeWidth = 2f * d
        line.color = if (playing) withAlpha(0xFF3CC4FF.toInt(), 0x66) else 0xFF3CC4FF.toInt()
        c.drawPath(path, line)
        path.lineTo(w, h)
        path.lineTo(0f, h)
        path.close()
        if (!playing) {
            fill.shader = LinearGradient(0f, 0f, 0f, h, 0xAA1E9BD7.toInt(), 0x221E9BD7, Shader.TileMode.CLAMP)
            fill.style = Paint.Style.FILL
            c.drawPath(path, fill)
            fill.shader = null
        }
        if (playing) {
            // the curve of the note that is playing: it opens and closes with the envelope, LFOs and matrix
            curve(path, liveCut, liveRes, w, h)
            line.strokeWidth = 2.5f * d
            line.color = 0xFFD8F4FF.toInt()
            c.drawPath(path, line)
            path.lineTo(w, h)
            path.lineTo(0f, h)
            path.close()
            fill.shader = LinearGradient(0f, 0f, 0f, h, 0xAA3CC4FF.toInt(), 0x223CC4FF, Shader.TileMode.CLAMP)
            fill.style = Paint.Style.FILL
            c.drawPath(path, fill)
            fill.shader = null
            val mx = (ln(liveCut.toDouble().coerceIn(20.0, 20000.0) / 20.0) / ln(1000.0)).toFloat() * w
            line.strokeWidth = 1f * d
            line.color = withAlpha(0xFFFFFFFF.toInt(), 0x66)
            c.drawLine(mx, 0f, mx, h, line)
        }
    }
}

/** Two cycles of an LFO shape. */
class LfoView(ctx: Context, private val hDp: Int = 72) : View(ctx) {
    private var shape = 0
    private val d = resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeJoin = Paint.Join.ROUND }
    private val rect = RectF()
    private val path = Path()

    /** How many cycles the LFO has run (below 0 when no note is playing) and its value from -1 to 1 right now. */
    private var liveC = -1.0
    private var liveV = 0.0

    fun set(shape: Int) {
        this.shape = shape
        invalidate()
    }

    fun setLive(cycles: Double, value: Double) {
        if (cycles < 0.0 && liveC < 0.0) return
        liveC = cycles
        liveV = value
        invalidate()
    }

    override fun onMeasure(w: Int, h: Int) {
        setMeasuredDimension(resolveSize((200 * d).toInt(), w), (hDp * d).toInt())
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        panelBg(c, rect, w, h, 0xFF10202E.toInt(), 0xFF0A141D.toInt(), d, fill)
        val pad = 10f * d
        val cy = h / 2f
        val ra = h / 2f - 10f * d
        line.strokeWidth = 1f
        line.color = withAlpha(0xFFFFFFFF.toInt(), 0x14)
        for (i in 1..3) c.drawLine(w * i / 4f, 0f, w * i / 4f, h, line)
        c.drawLine(pad, cy, w - pad, cy, line)
        val n = 200
        path.reset()
        for (i in 0..n) {
            val t = i / n.toDouble() * 2.0
            val cyc = if (t >= 2.0) 1 else t.toInt()
            val ph = t - cyc
            val sh = if (cyc == 0) 0.6 else -0.5
            val y = cy - ra * LfoMath.value(shape, ph, sh).toFloat()
            val x = pad + (w - 2 * pad) * i / n
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        line.strokeWidth = 2f * d
        line.color = C.BLUE
        c.drawPath(path, line)
        path.lineTo(w - pad, cy)
        path.lineTo(pad, cy)
        path.close()
        fill.shader = LinearGradient(0f, cy - ra, 0f, cy + ra, 0x6018B4F0, 0x1018B4F0, Shader.TileMode.CLAMP)
        fill.style = Paint.Style.FILL
        c.drawPath(path, fill)
        fill.shader = null
        if (liveC >= 0.0) {
            // a dot rides along the shape at the speed of the LFO (the display shows two cycles)
            val px = pad + (w - 2 * pad) * ((liveC % 2.0) / 2.0).toFloat()
            val py = cy - ra * liveV.toFloat().coerceIn(-1f, 1f)
            line.strokeWidth = 1f
            line.color = withAlpha(0xFFFFFFFF.toInt(), 0x30)
            c.drawLine(px, 0f, px, h, line)
            fill.style = Paint.Style.FILL
            fill.color = withAlpha(C.BLUE, 0x55)
            c.drawCircle(px, py, 9f * d, fill)
            fill.color = 0xFFFFFFFF.toInt()
            c.drawCircle(px, py, 4.5f * d, fill)
        }
    }
}
