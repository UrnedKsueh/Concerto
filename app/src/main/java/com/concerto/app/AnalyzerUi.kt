package com.concerto.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

private const val PLOT_BG = 0xFF14171F.toInt()

/** The frequency labels, in Hz, that the graphs draw lines at. */
private val LOG_MARKS = doubleArrayOf(20.0, 50.0, 100.0, 200.0, 500.0, 1000.0, 2000.0, 5000.0, 10000.0, 20000.0)

private fun hzLabel(f: Double): String = if (f >= 1000.0) (if (f % 1000.0 == 0.0) "${(f / 1000).toInt()}k" else "%.1fk".format(f / 1000)) else "${f.toInt()}"

/**
 * A view that redraws itself about thirty times a second while it is on screen, and that asks its tap to collect
 * sound for as long as it is. [tick] updates the data and the view is redrawn after it.
 */
abstract class TapView(ctx: Context, protected val tap: SpectrumTap) : View(ctx) {
    /** While true the picture stands still. */
    var frozen = false
    protected val d = resources.displayMetrics.density
    protected fun dp(v: Float) = v * d
    private var running = false
    private var last = 0L

    protected abstract fun tick()

    private val loop = object : Runnable {
        override fun run() {
            if (!running) return
            val now = System.nanoTime()
            if (now - last >= 28_000_000L) {
                last = now
                if (isShown) {
                    tick()
                    invalidate()
                }
            }
            postOnAnimation(this)
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        tap.on = true
        running = true
        postOnAnimation(loop)
    }

    override fun onDetachedFromWindow() {
        running = false
        tap.on = false
        removeCallbacks(loop)
        super.onDetachedFromWindow()
    }

    protected fun textPaint(size: Float, color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = size * d
        this.color = color
        typeface = Typeface.DEFAULT
    }
}

// ---- spectrum ----

/** The level of each frequency, drawn as a filled shape with a slower peak line, like a spectrum analyzer. */
class SpectrumView(ctx: Context, private val fx: AnalyzerFx) : TapView(ctx, fx.tap) {
    private val trace = SpectrumTrace(fx.tap)
    private val grid = Paint().apply { color = C.m(0xFF2A303C.toInt()); strokeWidth = 1f }
    private val label = textPaint(10f, C.DIM)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1.6f * d; color = C.ACC }
    private val peakLine = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1f * d; color = C.TEXT; alpha = 150 }
    private val cursorPaint = Paint().apply { color = C.TEXT; alpha = 120; strokeWidth = 1f }
    private val path = Path()
    private val peakPath = Path()
    private val plot = RectF()
    private var cursorX = -1f

    override fun tick() {
        trace.update(fx.get("smooth") / 100f, frozen)
    }

    override fun onMeasure(w: Int, h: Int) {
        setMeasuredDimension(dp(440f).toInt(), dp(220f).toInt())
    }

    private val logScale get() = fx.get("log") >= 0.5f

    private fun xAt(freq: Double): Float =
        if (logScale) plot.left + plot.width() * (ln(max(freq, 20.0) / 20.0) / ln(1000.0)).toFloat()
        else plot.left + plot.width() * (freq / 20000.0).toFloat()

    private fun freqAt(x: Float): Double {
        val t = ((x - plot.left) / plot.width()).coerceIn(0f, 1f).toDouble()
        return if (logScale) 20.0 * 1000.0.pow(t) else t * 20000.0
    }

    private fun dbY(db: Float): Float =
        plot.top + plot.height() * ((SpectrumTrace.TOP - db.coerceIn(SpectrumTrace.FLOOR, SpectrumTrace.TOP)) / (SpectrumTrace.TOP - SpectrumTrace.FLOOR))

    override fun onDraw(c: Canvas) {
        plot.set(dp(40f), dp(8f), width - dp(10f), height - dp(22f))
        c.drawColor(PLOT_BG)
        // level lines
        for (db in intArrayOf(0, -20, -40, -60, -80)) {
            val y = dbY(db.toFloat())
            c.drawLine(plot.left, y, plot.right, y, grid)
            c.drawText("$db", dp(8f), y + dp(3.5f), label)
        }
        // frequency lines
        val marks = if (logScale) LOG_MARKS else doubleArrayOf(0.0, 5000.0, 10000.0, 15000.0, 20000.0)
        for (f in marks) {
            val x = xAt(f)
            c.drawLine(x, plot.top, x, plot.bottom, grid)
            val t = if (f == 0.0) "0" else hzLabel(f)
            c.drawText(t, (x - label.measureText(t) / 2f).coerceIn(plot.left - dp(8f), width - label.measureText(t)), height - dp(6f), label)
        }

        val tilt = fx.get("tilt")
        path.rewind()
        peakPath.rewind()
        var x = plot.left
        var first = true
        val step = dp(2f)
        while (x <= plot.right + 0.5f) {
            val f0 = freqAt(x)
            val f1 = freqAt(min(x + step, plot.right))
            val y = dbY(trace.column(trace.avg, f0, f1, tilt))
            if (first) {
                path.moveTo(x, y)
                peakPath.moveTo(x, dbY(trace.column(trace.peak, f0, f1, tilt)))
                first = false
            } else {
                path.lineTo(x, y)
                peakPath.lineTo(x, dbY(trace.column(trace.peak, f0, f1, tilt)))
            }
            x += step
        }
        val line = Path(path)
        path.lineTo(plot.right, plot.bottom)
        path.lineTo(plot.left, plot.bottom)
        path.close()
        fill.color = C.ACC
        fill.alpha = 70
        c.save()
        c.clipRect(plot)
        c.drawPath(path, fill)
        if (fx.get("peak") >= 0.5f) c.drawPath(peakPath, peakLine)
        c.drawPath(line, stroke)
        c.restore()

        if (frozen) {
            val t = "FROZEN"
            c.drawText(t, plot.right - label.measureText(t) - dp(6f), plot.top + dp(14f), textPaint(10f, C.ACC).apply { typeface = Typeface.DEFAULT_BOLD })
        }
        if (cursorX >= 0f) {
            c.drawLine(cursorX, plot.top, cursorX, plot.bottom, cursorPaint)
            val f = freqAt(cursorX)
            val v = trace.column(trace.avg, f * 0.98, f * 1.02, tilt)
            val t = (if (f >= 1000.0) "%.2f kHz".format(f / 1000) else "%d Hz".format(f.toInt())) + "   " + "%.1f dB".format(v)
            c.drawText(t, plot.left + dp(8f), plot.top + dp(14f), textPaint(11f, C.TEXT))
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                cursorX = e.x.coerceIn(plot.left, plot.right)
                invalidate()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                cursorX = -1f
                invalidate()
            }
        }
        return true
    }
}

// ---- scope ----

/** The waveform of the last few milliseconds, held steady by starting each picture where the wave rises through zero. */
class ScopeView(ctx: Context, fx: AnalyzerFx) : TapView(ctx, fx.tap) {
    private val grid = Paint().apply { color = C.m(0xFF2A303C.toInt()); strokeWidth = 1f }
    private val zero = Paint().apply { color = C.m(0xFF3A4152.toInt()); strokeWidth = 1.5f }
    private val label = textPaint(10f, C.DIM)
    private val wave = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1.4f * d; color = C.ACC }
    private val raw = FloatArray(SPAN * 2)
    private val shown = FloatArray(SPAN)
    private val plot = RectF()
    private var lines = FloatArray(0)

    override fun tick() {
        if (frozen) return
        tap.latest(raw)
        var start = 0
        for (i in 0 until SPAN) {
            if (raw[i] <= 0f && raw[i + 1] > 0f) {
                start = i
                break
            }
        }
        System.arraycopy(raw, start, shown, 0, SPAN)
    }

    override fun onMeasure(w: Int, h: Int) {
        setMeasuredDimension(dp(440f).toInt(), dp(220f).toInt())
    }

    override fun onDraw(c: Canvas) {
        plot.set(dp(40f), dp(8f), width - dp(10f), height - dp(22f))
        c.drawColor(PLOT_BG)
        for (v in floatArrayOf(1f, 0.5f, 0f, -0.5f, -1f)) {
            val y = plot.centerY() - v * plot.height() / 2f * 0.96f
            c.drawLine(plot.left, y, plot.right, y, if (v == 0f) zero else grid)
            c.drawText(if (v == 0f) "0" else "%.1f".format(v), dp(8f), y + dp(3.5f), label)
        }
        val ms = SPAN * 1000.0 / SR
        c.drawText("%d ms".format(ms.toInt()), plot.right - dp(40f), height - dp(6f), label)
        val cols = plot.width().toInt().coerceAtLeast(1)
        if (lines.size < cols * 4) lines = FloatArray(cols * 4)
        val per = SPAN.toFloat() / cols
        for (x in 0 until cols) {
            val a = (x * per).toInt()
            val b = min(SPAN - 1, max(a, ((x + 1) * per).toInt()))
            var lo = shown[a]
            var hi = shown[a]
            for (i in a..b) {
                val v = shown[i]
                if (v < lo) lo = v
                if (v > hi) hi = v
            }
            val px = plot.left + x
            lines[x * 4] = px
            lines[x * 4 + 1] = plot.centerY() - hi.coerceIn(-1f, 1f) * plot.height() / 2f * 0.96f
            lines[x * 4 + 2] = px
            lines[x * 4 + 3] = plot.centerY() - lo.coerceIn(-1f, 1f) * plot.height() / 2f * 0.96f - 1f
        }
        c.drawLines(lines, 0, cols * 4, wave)
        if (frozen) c.drawText("FROZEN", plot.right - dp(60f), plot.top + dp(14f), textPaint(10f, C.ACC))
    }

    private companion object {
        const val SPAN = 2048
    }
}

// ---- equalizer graph ----

/**
 * The curve of the Equalizer with a dot for each band. Drag a dot sideways to move its frequency and up or down to
 * change its gain, and double tap it to set the gain back to zero. The sound going in is drawn faintly behind the curve.
 */
class EqGraph(
    ctx: Context,
    private val eq: EqFx,
    private val onBegin: () -> Unit,
    private val onChanged: () -> Unit,
    private val onSelect: (Int) -> Unit
) : TapView(ctx, eq.tap) {
    var selected = 1
        set(v) {
            field = v
            invalidate()
        }

    private val freqKeys = arrayOf("lf", "m1f", "m2f", "hf")
    private val gainKeys = arrayOf("lg", "m1g", "m2g", "hg")
    private val trace = SpectrumTrace(eq.tap)
    private val grid = Paint().apply { color = C.m(0xFF2A303C.toInt()); strokeWidth = 1f }
    private val zero = Paint().apply { color = C.m(0xFF3E4656.toInt()); strokeWidth = 1.5f }
    private val label = textPaint(10f, C.DIM)
    private val curve = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2f * d; color = 0xFFF6D365.toInt() }
    private val curveFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = 0xFFF6D365.toInt(); alpha = 40 }
    private val specFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = C.TEXT; alpha = 38 }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG)
    private val num = textPaint(11f, C.TEXT).apply { textAlign = Paint.Align.CENTER; typeface = Typeface.DEFAULT_BOLD }
    private val plot = RectF()
    private val freqs = DoubleArray(PTS) { 20.0 * 1000.0.pow(it / (PTS - 1.0)) }
    private val curvePath = Path()
    private val fillPath = Path()
    private val specPath = Path()

    private var drag = -1
    private var began = false
    private var downX = 0f
    private var downY = 0f
    private var grabDx = 0f
    private var grabDy = 0f
    private var moved = false
    private var lastTapAt = 0L
    private var lastTapNode = -1

    override fun tick() {
        trace.update(0.55f, frozen)
    }

    override fun onMeasure(w: Int, h: Int) {
        setMeasuredDimension(dp(440f).toInt(), dp(200f).toInt())
    }

    private fun xOf(f: Double) = plot.left + plot.width() * (ln(max(f, 20.0) / 20.0) / ln(1000.0)).toFloat()
    private fun freqAt(x: Float) = 20.0 * 1000.0.pow(((x - plot.left) / plot.width()).coerceIn(0f, 1f).toDouble())
    private fun yOf(g: Float) = plot.top + plot.height() * (RANGE - g) / (2f * RANGE)
    private fun gainAt(y: Float) = RANGE - 2f * RANGE * ((y - plot.top) / plot.height()).coerceIn(0f, 1f)

    private fun nodeX(i: Int) = xOf(eq.get(freqKeys[i]).toDouble())
    private fun nodeY(i: Int) = yOf(eq.get(gainKeys[i]))

    override fun onDraw(c: Canvas) {
        plot.set(dp(34f), dp(8f), width - dp(10f), height - dp(20f))
        c.drawColor(PLOT_BG)
        for (g in intArrayOf(18, 12, 6, 0, -6, -12, -18)) {
            val y = yOf(g.toFloat())
            c.drawLine(plot.left, y, plot.right, y, if (g == 0) zero else grid)
            val t = if (g > 0) "+$g" else "$g"
            c.drawText(t, dp(6f), y + dp(3.5f), label)
        }
        for (f in LOG_MARKS) {
            val x = xOf(f)
            c.drawLine(x, plot.top, x, plot.bottom, grid)
            val t = hzLabel(f)
            c.drawText(t, (x - label.measureText(t) / 2f).coerceIn(plot.left - dp(6f), width - label.measureText(t)), height - dp(6f), label)
        }

        c.save()
        c.clipRect(plot)
        // the sound behind the curve
        if (eq.get("spec") >= 0.5f) {
            specPath.rewind()
            specPath.moveTo(plot.left, plot.bottom)
            var x = plot.left
            val step = dp(3f)
            while (x <= plot.right + 0.5f) {
                val f0 = freqAt(x)
                val f1 = freqAt(min(x + step, plot.right))
                val db = trace.column(trace.avg, f0, f1, 3f).coerceIn(SpectrumTrace.FLOOR, 0f)
                specPath.lineTo(x, plot.bottom - plot.height() * (db - SpectrumTrace.FLOOR) / -SpectrumTrace.FLOOR)
                x += step
            }
            specPath.lineTo(plot.right, plot.bottom)
            specPath.close()
            c.drawPath(specPath, specFill)
        }
        // the curve
        val resp = eq.responseCurve(freqs)
        curvePath.rewind()
        fillPath.rewind()
        val zeroY = yOf(0f)
        fillPath.moveTo(xOf(freqs[0]), zeroY)
        for (i in freqs.indices) {
            val x = xOf(freqs[i])
            val y = yOf(resp[i].toFloat().coerceIn(-RANGE, RANGE))
            if (i == 0) curvePath.moveTo(x, y) else curvePath.lineTo(x, y)
            fillPath.lineTo(x, y)
        }
        fillPath.lineTo(xOf(freqs[freqs.size - 1]), zeroY)
        fillPath.close()
        val live = eq.enabled
        curve.alpha = if (live) 255 else 110
        curveFill.alpha = if (live) 40 else 15
        c.drawPath(fillPath, curveFill)
        c.drawPath(curvePath, curve)
        c.restore()

        // the dots
        for (i in 0 until 4) {
            val cx = nodeX(i)
            val cy = nodeY(i)
            val r = dp(if (i == selected) 12f else 10f)
            dot.style = Paint.Style.FILL
            dot.color = if (i == selected) COLORS[i] else PLOT_BG
            c.drawCircle(cx, cy, r, dot)
            dot.style = Paint.Style.STROKE
            dot.strokeWidth = 2f * d
            dot.color = COLORS[i]
            c.drawCircle(cx, cy, r, dot)
            num.color = if (i == selected) PLOT_BG else COLORS[i]
            c.drawText((i + 1).toString(), cx, cy + dp(4f), num)
        }
    }

    private fun nearest(x: Float, y: Float): Int {
        var best = -1
        var bd = dp(30f) * dp(30f)
        for (i in 0 until 4) {
            val dx = nodeX(i) - x
            val dy = nodeY(i) - y
            val dd = dx * dx + dy * dy
            if (dd <= bd) {
                bd = dd
                best = i
            }
        }
        return best
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val i = nearest(e.x, e.y)
                if (i < 0) return false
                parent?.requestDisallowInterceptTouchEvent(true)
                drag = i
                began = false
                moved = false
                downX = e.x
                downY = e.y
                grabDx = nodeX(i) - e.x
                grabDy = nodeY(i) - e.y
                selected = i
                onSelect(i)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (drag < 0) return false
                if (!moved && abs(e.x - downX) + abs(e.y - downY) < dp(6f)) return true
                moved = true
                if (!began) {
                    began = true
                    onBegin()
                }
                val f = Math.round(freqAt(e.x + grabDx)).toFloat()
                val g = Math.round(gainAt(e.y + grabDy) * 10f) / 10f
                eq.set(freqKeys[drag], f)
                eq.set(gainKeys[drag], g)
                onChanged()
                invalidate()
                return true
            }
            MotionEvent.ACTION_UP -> {
                val i = drag
                drag = -1
                if (i >= 0 && !moved) {
                    val now = System.currentTimeMillis()
                    if (lastTapNode == i && now - lastTapAt < 350L) {
                        // A double tap puts the band's gain back to zero.
                        onBegin()
                        eq.set(gainKeys[i], 0f)
                        onChanged()
                        lastTapNode = -1
                    } else {
                        lastTapNode = i
                        lastTapAt = now
                    }
                }
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                drag = -1
                return true
            }
        }
        return super.onTouchEvent(e)
    }

    companion object {
        /** The dot colours of the four bands. The same colours tint the band names under the graph. */
        val COLORS = intArrayOf(0xFFB794F6.toInt(), 0xFFF687B3.toInt(), 0xFFF6AD55.toInt(), 0xFF5EEAD4.toInt())
        private const val RANGE = 18f
        private const val PTS = 140
    }
}
