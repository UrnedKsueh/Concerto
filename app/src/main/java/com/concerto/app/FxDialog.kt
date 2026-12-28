package com.concerto.app

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

private const val VIZ_BG = 0xFF14171F.toInt()

/** The settings of an effect window, kept in the form the live effect knobs understand. It never touches sound. */
class FormFx(val def: FxDef) : RtEffect("form", build(def)) {
    companion object {
        private fun stepFor(p: FxParam): Float {
            val range = p.max - p.min
            return when {
                p.unit == "s" || p.unit == "octaves" -> if (range > 20) 0.1f else 0.01f
                p.unit == "Hz" || p.unit == "semitones" || p.unit == "bands" -> 1f
                range >= 100 -> 1f
                range >= 20 -> 0.5f
                range >= 2 -> 0.1f
                else -> 0.01f
            }
        }

        fun build(def: FxDef): List<ParamDef> = def.params.map { p ->
            val ch = p.choices
            if (ch != null) {
                val top = (ch.size - 1).toFloat()
                ParamDef(p.key, p.label, 0f, top, p.def.toFloat().coerceIn(0f, top), "", 1f, 0)
            } else {
                val step = stepFor(p)
                val decimals = when {
                    step >= 1f -> 0
                    step >= 0.1f -> 1
                    else -> 2
                }
                // A setting that spans a hundred times or more is easier to set when the knob moves evenly per octave.
                val log = p.min > 0.0 && p.max / p.min >= 100.0 && p.unit != "dB" && p.unit != "%"
                ParamDef(p.key, p.label, p.min.toFloat(), p.max.toFloat(), p.def.toFloat(), p.unit, step, decimals, log = log)
            }
        }
    }

    override fun process(buf: FloatArray, frames: Int) {}
    override fun reset() {}

    /** A setting as a double. A setting that does not exist reads as 0, so a picture can never crash the window. */
    fun v(key: String): Double = if (indexOf(key) >= 0) get(key).toDouble() else 0.0
}

private fun fmt(v: Double, decimals: Int = 1): String = String.format(Locale.US, "%." + decimals + "f", v)

/** Draws the picture that goes with an effect (see [FxCurves]). It follows the knobs live. */
class FxVizView(ctx: Context, private val id: String, private val fx: FormFx) : View(ctx) {
    private val d = resources.displayMetrics.density
    private fun dp(v: Float) = v * d
    private val kind = FxCurves.kindOf(id)
    private val grid = Paint().apply { color = C.m(0xFF2A303C.toInt()); strokeWidth = 1f }
    private val zero = Paint().apply { color = C.m(0xFF3E4656.toInt()); strokeWidth = 1.5f }
    private val dash = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = C.m(0xFF4A5366.toInt()); strokeWidth = 1.2f * d; style = Paint.Style.STROKE
        pathEffect = android.graphics.DashPathEffect(floatArrayOf(6f * d, 5f * d), 0f)
    }
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = C.DIM; textSize = 10f * d }
    private val curve = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2f * d; color = 0xFFF6D365.toInt(); strokeJoin = Paint.Join.ROUND }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = 0xFFF6D365.toInt(); alpha = 45 }
    private val bar = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = 0xFFF6D365.toInt() }
    private val big = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = C.TEXT; textSize = 30f * d; typeface = Typeface.DEFAULT_BOLD; textAlign = Paint.Align.CENTER }
    private val small = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = C.DIM; textSize = 13f * d; textAlign = Paint.Align.CENTER }
    private val plot = RectF()
    private val path = Path()
    private val freqs = DoubleArray(150) { 20.0 * 1000.0.pow(it / 149.0) }
    private val marks = doubleArrayOf(50.0, 100.0, 200.0, 500.0, 1000.0, 2000.0, 5000.0, 10000.0)

    fun hasPicture() = kind != FxCurves.NONE

    var onSlide: (() -> Unit)? = null

    override fun onTouchEvent(e: android.view.MotionEvent): Boolean {
        if (kind != FxCurves.READOUT) return super.onTouchEvent(e)
        if (e.actionMasked == android.view.MotionEvent.ACTION_DOWN) {
            if (e.y < dp(72f)) return false
            parent?.requestDisallowInterceptTouchEvent(true)
        }
        if (e.actionMasked == android.view.MotionEvent.ACTION_CANCEL) return true
        val def = fx.defs[0]
        val t = ((e.x - dp(24f)) / (width - dp(48f))).coerceIn(0f, 1f)
        val raw = if (def.log) def.min * (def.max / def.min).toDouble().pow(t.toDouble()).toFloat() else def.min + (def.max - def.min) * t
        val step = if (def.step > 0f) def.step else 1f
        fx.set(def.key, Math.round(raw / step) * step)
        onSlide?.invoke()
        invalidate()
        return true
    }

    override fun onMeasure(w: Int, h: Int) {
        val wide = MeasureSpec.getSize(w).let { if (it > 0) it else dp(300f).toInt() }
        setMeasuredDimension(wide, dp(if (kind == FxCurves.READOUT) 112f else 156f).toInt())
    }

    private fun caption(c: Canvas, text: String) = c.drawText(text, dp(10f), dp(15f), label)

    override fun onDraw(c: Canvas) {
        val bg = Paint().apply { color = VIZ_BG }
        c.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), dp(8f), dp(8f), bg)
        when (kind) {
            FxCurves.FREQ -> drawFreq(c)
            FxCurves.DYN -> drawDyn(c)
            FxCurves.FADE -> drawFade(c)
            FxCurves.ECHO -> drawEcho(c)
            FxCurves.DECAY -> drawDecay(c)
            FxCurves.LFO -> drawLfo(c)
            FxCurves.READOUT -> drawReadout(c)
            FxCurves.PARAM -> drawParam(c)
        }
    }

    private fun setPlot(left: Float = 36f, top: Float = 24f, right: Float = 10f, bottom: Float = 20f) {
        plot.set(dp(left), dp(top), width - dp(right), height - dp(bottom))
    }

    private fun drawFreq(c: Canvas) {
        val resp = FxCurves.response(id, { fx.v(it) }, freqs, SR) ?: return
        var m = 0.0
        for (x in resp) m = max(m, abs(x))
        val range = (ceil(max(m, 1.0) / 6.0) * 6.0).coerceIn(12.0, 48.0).toFloat()
        caption(c, "Level by frequency")
        setPlot()
        fun xOf(f: Double) = plot.left + plot.width() * (ln(f / 20.0) / ln(1000.0)).toFloat()
        fun yOf(db: Double) = plot.centerY() - (db.toFloat().coerceIn(-range, range) / range) * plot.height() / 2f
        for (g in listOf(-range, -range / 2, 0f, range / 2, range)) {
            val y = yOf(g.toDouble())
            c.drawLine(plot.left, y, plot.right, y, if (g == 0f) zero else grid)
            val t = if (g > 0) "+" + g.roundToInt() else g.roundToInt().toString()
            c.drawText(t, dp(6f), y + dp(3.5f), label)
        }
        for (f in marks) {
            val x = xOf(f)
            c.drawLine(x, plot.top, x, plot.bottom, grid)
            val t = if (f >= 1000) (f / 1000).roundToInt().toString() + "k" else f.roundToInt().toString()
            c.drawText(t, x - label.measureText(t) / 2f, height - dp(6f), label)
        }
        path.rewind()
        val fillPath = Path()
        fillPath.moveTo(xOf(freqs[0]), yOf(0.0))
        for (i in freqs.indices) {
            val x = xOf(freqs[i])
            val y = yOf(resp[i])
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            fillPath.lineTo(x, y)
        }
        fillPath.lineTo(xOf(freqs[freqs.size - 1]), yOf(0.0))
        fillPath.close()
        c.save()
        c.clipRect(plot)
        c.drawPath(fillPath, fill)
        c.drawPath(path, curve)
        c.restore()
    }

    private fun drawDyn(c: Canvas) {
        val p = { k: String -> fx.v(k) }
        caption(c, "Output level by input level (dB)")
        setPlot(left = 40f, bottom = 22f)
        val lo = -60.0
        var maxOut = 0.0
        val ys = DoubleArray(61) { i -> (FxCurves.transfer(id, p, lo + i) ?: (lo + i)).also { maxOut = max(maxOut, it) } }
        val top = (ceil(max(maxOut, 0.0) / 6.0) * 6.0).coerceIn(6.0, 24.0)
        fun xOf(db: Double) = plot.left + plot.width() * ((db - lo) / (0.0 - lo)).toFloat()
        fun yOf(db: Double) = plot.bottom - plot.height() * (((db.coerceIn(lo, top)) - lo) / (top - lo)).toFloat()
        var g = -60
        while (g <= 0) {
            val x = xOf(g.toDouble())
            c.drawLine(x, plot.top, x, plot.bottom, grid)
            c.drawText(g.toString(), x - label.measureText(g.toString()) / 2f, height - dp(6f), label)
            g += 20
        }
        var gy = -60
        while (gy <= top.toInt()) {
            val y = yOf(gy.toDouble())
            c.drawLine(plot.left, y, plot.right, y, grid)
            c.drawText(gy.toString(), dp(6f), y + dp(3.5f), label)
            gy += 20
        }
        // The straight line is the sound with nothing done to it.
        c.drawLine(xOf(lo), yOf(lo), xOf(0.0), yOf(0.0), dash)
        val th = when (id) {
            "compressor", "gate" -> fx.v("th")
            "limiter", "hardlimit" -> fx.v("ceil")
            else -> null
        }
        if (th != null && th > lo && th < 0.0) c.drawLine(xOf(th), plot.top, xOf(th), plot.bottom, dash)
        path.rewind()
        for (i in ys.indices) {
            val x = xOf(lo + i)
            val y = yOf(ys[i])
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        c.save()
        c.clipRect(plot)
        c.drawPath(path, curve)
        c.restore()
    }

    private fun drawFade(c: Canvas) {
        caption(c, "Gain along the fade")
        setPlot(left = 34f, bottom = 22f)
        val kindN = fx.v("curve").toInt()
        val a = fx.v("a")
        val b = fx.v("b")
        val top = max(100.0, max(a, b))
        fun xOf(t: Double) = plot.left + plot.width() * t.toFloat()
        fun yOf(g: Double) = plot.bottom - plot.height() * (g / (top / 100.0)).toFloat().coerceIn(0f, 1f)
        for (g in listOf(0.0, 0.5, 1.0)) {
            val y = yOf(g)
            c.drawLine(plot.left, y, plot.right, y, grid)
            c.drawText((g * 100).roundToInt().toString() + "%", dp(4f), y + dp(3.5f), label)
        }
        c.drawText("start", plot.left, height - dp(6f), label)
        c.drawText("end", plot.right - label.measureText("end"), height - dp(6f), label)
        path.rewind()
        val fillPath = Path()
        fillPath.moveTo(xOf(0.0), plot.bottom)
        for (i in 0..80) {
            val t = i / 80.0
            val g = FxCurves.fadeGain(kindN, a, b, t)
            val x = xOf(t)
            val y = yOf(g)
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            fillPath.lineTo(x, y)
        }
        fillPath.lineTo(xOf(1.0), plot.bottom)
        fillPath.close()
        c.drawPath(fillPath, fill)
        c.drawPath(path, curve)
    }

    private fun drawEcho(c: Canvas) {
        val t = fx.v("t")
        val n = fx.v("n").toInt().coerceIn(1, 40)
        val lv = FxCurves.echoLevels(fx.v("dec"), n, fx.v("wet"))
        caption(c, "Echoes over time")
        setPlot(left = 12f, bottom = 22f)
        val top = max(1.0, lv.max())
        val span = max(t * n, 0.05)
        val w = max(dp(3f), min(dp(10f), plot.width() / (n + 2) / 2f))
        c.drawLine(plot.left, plot.bottom, plot.right, plot.bottom, zero)
        for (k in lv.indices) {
            val x = plot.left + w + (plot.width() - 2 * w) * (k * t / span).toFloat().coerceIn(0f, 1f)
            val h = plot.height() * (lv[k] / top).toFloat()
            bar.alpha = if (k == 0) 120 else 255
            bar.color = if (k == 0) C.TEXT else 0xFFF6D365.toInt()
            c.drawRoundRect(x - w / 2, plot.bottom - h, x + w / 2, plot.bottom, w / 3, w / 3, bar)
        }
        bar.color = 0xFFF6D365.toInt()
        bar.alpha = 255
        c.drawText("0 s", plot.left, height - dp(6f), label)
        val end = fmt(t * n, 2) + " s"
        c.drawText(end, plot.right - label.measureText(end), height - dp(6f), label)
    }

    private fun drawDecay(c: Canvas) {
        caption(c, "Level over time")
        setPlot(left = 38f, bottom = 22f)
        val tail = max(fx.v("tail"), 0.1)
        val wet = fx.v("wet")
        val dry = fx.v("dry")
        val room = fx.v("room") / 100.0
        val lo = -60.0
        val hi = 12.0
        fun yOf(db: Double) = plot.bottom - plot.height() * (((db.coerceIn(lo, hi)) - lo) / (hi - lo)).toFloat()
        var g = -60
        while (g <= 0) {
            val y = yOf(g.toDouble())
            c.drawLine(plot.left, y, plot.right, y, grid)
            c.drawText(g.toString(), dp(6f), y + dp(3.5f), label)
            g += 20
        }
        val x0 = plot.left + dp(6f)
        val xe = plot.right
        // The dry sound, then a few early reflections, then the tail dying away.
        bar.color = C.TEXT
        bar.alpha = 140
        c.drawRect(x0 - dp(2f), yOf(dry), x0 + dp(2f), plot.bottom, bar)
        bar.color = 0xFFF6D365.toInt()
        bar.alpha = 255
        val gap = 0.012 + room * 0.04
        for (k in 1..6) {
            val x = x0 + (xe - x0) * (k * gap / tail).toFloat().coerceIn(0f, 1f)
            c.drawRect(x - dp(1f), yOf(wet - 3.0 * k), x + dp(1f), plot.bottom, bar)
        }
        path.rewind()
        for (i in 0..80) {
            val t = i / 80.0
            val db = wet - 60.0 * t
            val x = x0 + (xe - x0) * t.toFloat()
            val y = yOf(db)
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        c.drawPath(path, curve)
        c.drawText("0 s", plot.left, height - dp(6f), label)
        val end = fmt(tail, 1) + " s"
        c.drawText(end, plot.right - label.measureText(end), height - dp(6f), label)
    }

    private fun drawLfo(c: Canvas) {
        caption(c, "Volume over two cycles")
        setPlot(left = 34f, bottom = 22f)
        val wave = fx.v("w").toInt()
        val depth = fx.v("d")
        val ph = fx.v("ph") / 360.0
        fun yOf(g: Double) = plot.bottom - plot.height() * g.toFloat().coerceIn(0f, 1f)
        for (g in listOf(0.0, 0.5, 1.0)) {
            val y = yOf(g)
            c.drawLine(plot.left, y, plot.right, y, grid)
            c.drawText((g * 100).roundToInt().toString() + "%", dp(4f), y + dp(3.5f), label)
        }
        path.rewind()
        val fillPath = Path()
        fillPath.moveTo(plot.left, plot.bottom)
        val steps = 240
        for (i in 0..steps) {
            val u = i / steps.toDouble()
            val g = FxCurves.tremoloGain(wave, depth, u * 2.0 + ph)
            val x = plot.left + plot.width() * u.toFloat()
            val y = yOf(g)
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            fillPath.lineTo(x, y)
        }
        fillPath.lineTo(plot.right, plot.bottom)
        fillPath.close()
        c.drawPath(fillPath, fill)
        c.drawPath(path, curve)
        val rate = fmt(fx.v("f"), 1) + " Hz"
        c.drawText(rate, plot.right - label.measureText(rate), dp(15f), label)
    }

    private fun drawParam(c: Canvas) {
        setPlot(left = 12f, bottom = 12f)
        val w = plot.width()
        val h = plot.height()
        fun x(t: Float) = plot.left + w * t
        fun y(v: Float) = plot.bottom - h * v.coerceIn(0f, 1f)
        fun column(t: Float, v: Float, wide: Float) = c.drawRect(x(t), y(v), x(t + wide), plot.bottom, bar)
        fun trace(paint: Paint, points: Int, value: (Float) -> Float) {
            path.rewind()
            for (i in 0..points) {
                val t = i / points.toFloat()
                if (i == 0) path.moveTo(x(t), y(value(t))) else path.lineTo(x(t), y(value(t)))
            }
            c.drawPath(path, paint)
        }
        fun v(key: String) = fx.v(key).toFloat()
        when (id) {
            "bandeq" -> {
                caption(c, "Gain by band (dB)")
                c.drawLine(plot.left, y(0.5f), plot.right, y(0.5f), zero)
                for (i in 0 until 10) {
                    val top = y(0.5f + v("b$i") / 40f)
                    val mid = y(0.5f)
                    c.drawRect(x(i / 10f + 0.02f), min(top, mid), x(i / 10f + 0.08f), max(top, mid), bar)
                }
            }
            "glide" -> {
                caption(c, "Tempo (solid) and pitch (dashed)")
                trace(curve, 1) { t -> (v("t0") + (v("t1") - v("t0")) * t + 90f) / 390f }
                trace(dash, 1) { t -> (v("p0") + (v("p1") - v("p0")) * t + 24f) / 48f }
            }
            "pop" -> {
                caption(c, "Spike limit (illustration)")
                val limit = 0.5f + 0.45f * v("th") / 900f
                val half = 0.01f + 0.1f * v("w") / 40f
                c.drawLine(plot.left, y(limit), plot.right, y(limit), dash)
                trace(curve, 200) { t -> if (kotlin.math.abs(t - 0.5f) < half) 0.98f else 0.4f + 0.12f * kotlin.math.sin(t * 40f) }
            }
            "nr" -> {
                caption(c, "Noise floor before and after (illustration)")
                val after = 0.6f * (1f - v("red") / 60f)
                for (i in 0 until 24) {
                    bar.alpha = 70
                    column(i / 24f, 0.6f + 0.05f * kotlin.math.sin(i * 1.7f), 0.03f)
                    bar.alpha = 255
                    column(i / 24f, after, 0.03f)
                }
            }
            "peakrebuild" -> {
                caption(c, "Clipped and rebuilt peaks (illustration)")
                val clip = 0.4f * v("th") / 100f
                val peak = 0.45f * 10f.pow(v("ceil") / 20f)
                trace(dash, 200) { t -> 0.5f + (0.55f * kotlin.math.sin(t * 12.566f)).coerceIn(-clip, clip) }
                trace(curve, 200) { t -> 0.5f + peak * kotlin.math.sin(t * 12.566f) }
            }
            "vocoder" -> {
                val n = v("bands").toInt().coerceAtLeast(1)
                caption(c, "$n bands, noise in blue (illustration)")
                val noise = v("noise") / 100f
                for (i in 0 until n) {
                    val level = 0.35f + 0.5f * kotlin.math.abs(kotlin.math.sin(i * 0.9f))
                    bar.color = 0xFFF6D365.toInt()
                    column(i / n.toFloat(), level, 0.7f / n)
                    bar.color = 0xFF5B8CFF.toInt()
                    column(i / n.toFloat(), level * noise, 0.7f / n)
                }
                bar.color = 0xFFF6D365.toInt()
            }
            "shorten" -> {
                caption(c, "Silence before (top) and after (bottom)")
                val before = max(v("min"), 1f)
                val after = min(v("keep"), before)
                fun row(top: Float, gap: Float) {
                    val g = 0.5f * gap / before
                    c.drawRect(x(0f), y(top), x(0.25f), y(top - 0.3f), bar)
                    c.drawRect(x(0.25f + g), y(top), x(0.5f + g), y(top - 0.3f), bar)
                }
                row(0.95f, before)
                row(0.4f, after)
            }
        }
    }

    private fun drawReadout(c: Canvas) {
        val cx = width / 2f
        var bigText = ""
        var line = ""
        var meter = Float.NaN
        when (id) {
            "amplify" -> {
                val db = fx.v("db")
                bigText = (if (db > 0.0) "+" else "") + fmt(db) + " dB"
                val r = FxCurves.gainRatio(db)
                line = if (abs(db) < 0.05) "No change" else if (db > 0) "About " + fmt(r, 2) + " times louder" else "About " + fmt(1.0 / r, 2) + " times quieter"
                meter = ((db + 40.0) / 80.0).toFloat().coerceIn(0f, 1f)
            }
            "matchloudness" -> {
                val t = fx.v("target")
                bigText = fmt(t, 0) + " LUFS"
                line = "Broadcast uses -23. Streaming sites use about -14."
                meter = ((t + 40.0) / 35.0).toFloat().coerceIn(0f, 1f)
            }
            "pitch" -> {
                val st = fx.v("st")
                bigText = (if (st > 0.0) "+" else "") + fmt(st, if (st == Math.rint(st)) 0 else 1) + " semitones"
                line = "Speed " + fmt(FxCurves.pitchRatio(st), 3) + " times, " + (st * 100).roundToInt() + " cents"
                meter = ((st + 24.0) / 48.0).toFloat().coerceIn(0f, 1f)
            }
            "deepstretch" -> {
                bigText = fmt(fx.v("f"), 0) + "x longer"
                line = "A very slow, smooth stretch with a " + fmt(fx.v("w") * 1000, 0) + " ms window"
            }
        }
        c.drawText(bigText, cx, dp(46f), big)
        c.drawText(line, cx, dp(68f), small)
        val def = fx.defs[0]
        val now = fx.get(def.key)
        meter = if (def.log) (ln((now / def.min).toDouble()) / ln((def.max / def.min).toDouble())).toFloat() else (now - def.min) / (def.max - def.min)
        if (!meter.isNaN()) {
            val l = dp(24f)
            val r = width - dp(24f)
            val y = dp(90f)
            val track = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = C.m(0xFF2A303C.toInt()) }
            c.drawRoundRect(l, y - dp(3f), r, y + dp(3f), dp(3f), dp(3f), track)
            val x = l + (r - l) * meter
            val mid = if (id == "amplify" || id == "pitch") (l + r) / 2f else l
            c.drawRoundRect(min(mid, x), y - dp(3f), max(mid, x), y + dp(3f), dp(3f), dp(3f), bar)
            c.drawCircle(x, y, dp(7f), bar)
        }
    }
}

/**
 * The window for an effect's settings. It shows what the effect will do as a picture where that makes sense, and it uses the same
 * knobs as the live effects. [onOk] gets the values when Apply is tapped.
 */
fun showFxDialog(act: Activity, def: FxDef, onOk: (Map<String, Double>) -> Unit) {
    if (def.params.isEmpty()) {
        onOk(emptyMap())
        return
    }
    val dc = dialogContext(act)
    val d = act.resources.displayMetrics.density
    fun dp(v: Int) = (v * d).toInt()
    val fx = FormFx(def)
    FxDefs.remembered(def.id)?.let { saved -> for (p in def.params) saved[p.key]?.let { fx.set(p.key, it.toFloat()) } }

    val viz = FxVizView(dc, def.id, fx)
    val controls = ArrayList<ParamControl>()
    val chipRows = ArrayList<() -> Unit>()
    val hooks = FxHooks({}, { viz.invalidate() })

    val col = LinearLayout(dc).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(18), dp(4), dp(18), dp(6))
    }
    if (viz.hasPicture()) col.addView(viz, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(10) })

    // Choices come first, as chips, because they decide what the knobs mean.
    for (p in def.params) {
        val ch = p.choices ?: continue
        col.addView(TextView(dc).apply {
            text = p.label
            textSize = 12f
            setTextColor(C.DIM)
            setPadding(dp(2), dp(6), 0, dp(4))
        })
        val row = LinearLayout(dc).apply { orientation = LinearLayout.HORIZONTAL }
        val chips = ArrayList<TextView>()
        fun paint() {
            val sel = fx.get(p.key).toInt()
            for ((i, t) in chips.withIndex()) {
                t.setTextColor(if (i == sel) 0xFF14171F.toInt() else C.TEXT)
                t.background = GradientDrawable().apply {
                    cornerRadius = dp(16).toFloat()
                    setColor(if (i == sel) C.ACC else C.m(0xFF2A303C.toInt()))
                }
            }
        }
        for ((i, name) in ch.withIndex()) {
            val t = TextView(dc).apply {
                text = name
                textSize = 13f
                setPadding(dp(14), dp(8), dp(14), dp(8))
                setOnClickListener {
                    fx.set(p.key, i.toFloat())
                    paint()
                    viz.invalidate()
                }
            }
            chips.add(t)
            row.addView(t, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(8) })
        }
        paint()
        chipRows.add { paint() }
        col.addView(HorizontalScrollView(dc).apply {
            isHorizontalScrollBarEnabled = false
            addView(row)
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    // The knobs, three to a row.
    val nums = def.params.filter { it.choices == null }
    for (group in nums.chunked(3)) {
        val row = LinearLayout(dc).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_HORIZONTAL
            weightSum = 3f
        }
        for (p in group) {
            val pc = ParamControl(dc, fx, fx.defs[fx.indexOf(p.key)], ParamControl.BIG, hooks)
            controls.add(pc)
            row.addView(pc, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
        col.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(12) })
    }

    if (FxCurves.kindOf(def.id) == FxCurves.READOUT) {
        controls.firstOrNull()?.let { first ->
            first.getChildAt(0).visibility = View.GONE
            first.getChildAt(1).visibility = View.GONE
            viz.onSlide = { first.refresh(false) }
        }
    }

    val dlg = dlgBuilder(act)
        .setTitle(def.name)
        .setView(ScrollView(dc).apply { addView(col) })
        .setNegativeButton("Cancel", null)
        .setNeutralButton("Reset", null)
        .setPositiveButton("Apply", null)
        .create()
    dlg.setOnShowListener {
        // The buttons are set after the window shows, so Reset does not close it.
        dlg.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
            fx.resetValues()
            for (c in controls) c.refresh(false)
            for (r in chipRows) r()
            viz.invalidate()
        }
        dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val out = HashMap<String, Double>()
            for (p in def.params) out[p.key] = fx.v(p.key).coerceIn(p.min, p.max)
            FxDefs.remember(def.id, out)
            dlg.dismiss()
            onOk(out)
        }
    }
    dlg.show()
}
