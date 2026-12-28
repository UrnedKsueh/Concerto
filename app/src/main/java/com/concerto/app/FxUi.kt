package com.concerto.app

import android.animation.ValueAnimator
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.SystemClock
import android.text.InputType
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

val FX_PURPLE = 0xFF8A6CF2.toInt()
private val FX_GREY get() = C.m(0xFF4B5262.toInt())
private val FX_OFF get() = C.m(0xFF4A5163.toInt())
private val FX_WIN get() = C.m(0xFF2A2E39.toInt())
private val FX_TITLE get() = C.m(0xFF20242D.toInt())
private val FX_GROUP get() = C.m(0xFF232834.toInt())

/** How far the floating effect windows can be scaled with their corner grip. */
private const val FX_MIN_SCALE = 0.4f
private const val FX_MAX_SCALE = 2.2f

private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
private const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

private fun Context.dpi(v: Float): Int = (v * resources.displayMetrics.density + 0.5f).toInt()

private fun roundBg(color: Int, radiusDp: Float, ctx: Context, stroke: Int = 0): GradientDrawable =
    GradientDrawable().apply {
        setColor(color)
        cornerRadius = ctx.dpi(radiusDp).toFloat()
        if (stroke != 0) setStroke(ctx.dpi(1f), stroke)
    }

/** What the effect UI needs from the app: an undo checkpoint before an edit, and a nudge after one. */
class FxHooks(val begin: () -> Unit, val changed: () -> Unit)

// ---- knob ----

class KnobView(ctx: Context, private val sizeDp: Int) : View(ctx) {
    var min = 0f
    var max = 1f
    var def = 0f
    /** Moves evenly per octave. Needs min above zero. */
    var log = false
    var value = 0f
        private set
    var onBegin: (() -> Unit)? = null
    var onValue: ((Float) -> Unit)? = null

    private val d = resources.displayMetrics.density
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val oval = RectF()
    private var shown = 0f
    private var press = 0f
    private var anim: ValueAnimator? = null
    private var pressAnim: ValueAnimator? = null
    private var downX = 0f
    private var downY = 0f
    private var startVal = 0f
    private var moved = false
    private var lastTap = 0L

    private fun frac(v: Float): Float =
        if (max <= min) 0f
        else if (log && min > 0f) (ln(v.coerceIn(min, max) / min) / ln(max / min)).coerceIn(0f, 1f)
        else ((v - min) / (max - min)).coerceIn(0f, 1f)

    fun setValue(v: Float, animate: Boolean) {
        value = v.coerceIn(min, max)
        val target = frac(value)
        anim?.cancel()
        if (!animate) {
            shown = target
            invalidate()
            return
        }
        val a = ValueAnimator.ofFloat(shown, target)
        a.duration = 180
        a.interpolator = DecelerateInterpolator()
        a.addUpdateListener {
            shown = it.animatedValue as Float
            invalidate()
        }
        anim = a
        a.start()
    }

    private fun animatePress(to: Float) {
        pressAnim?.cancel()
        val a = ValueAnimator.ofFloat(press, to)
        a.duration = 140
        a.interpolator = OvershootInterpolator(2f)
        a.addUpdateListener {
            press = it.animatedValue as Float
            invalidate()
        }
        pressAnim = a
        a.start()
    }

    override fun onMeasure(w: Int, h: Int) {
        val s = (sizeDp * d).toInt()
        setMeasuredDimension(s, s)
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val cx = w / 2f
        val cy = w / 2f
        val sw = (if (sizeDp >= 44) 4.5f else 3.2f) * d
        val r = w / 2f - sw / 2f - 1f * d
        oval.set(cx - r, cy - r, cx + r, cy + r)
        p.style = Paint.Style.STROKE
        p.strokeCap = Paint.Cap.ROUND
        p.strokeWidth = sw
        p.color = C.m(0xFF3A4054.toInt())
        c.drawArc(oval, 135f, 270f, false, p)
        if (shown > 0.002f) {
            p.color = FX_PURPLE
            c.drawArc(oval, 135f, 270f * shown, false, p)
        }
        val ri = (r - sw / 2f - 2.5f * d) * (1f + 0.06f * press)
        p.style = Paint.Style.FILL
        p.color = C.m(0xFF2B3040.toInt())
        c.drawCircle(cx, cy, ri, p)
        p.style = Paint.Style.STROKE
        p.strokeWidth = 1.6f * d
        p.color = if (press > 0.5f) FX_PURPLE else 0xFF9AA3B8.toInt()
        c.drawCircle(cx, cy, ri, p)
        val ang = Math.toRadians((135f + 270f * shown).toDouble())
        val x0 = cx + cos(ang).toFloat() * ri * 0.25f
        val y0 = cy + sin(ang).toFloat() * ri * 0.25f
        val x1 = cx + cos(ang).toFloat() * ri * 0.85f
        val y1 = cy + sin(ang).toFloat() * ri * 0.85f
        p.strokeWidth = 2.2f * d
        p.color = C.TEXT
        c.drawLine(x0, y0, x1, y1, p)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                downX = e.x
                downY = e.y
                startVal = value
                moved = false
                animatePress(1f)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val dist = (downY - e.y) + (e.x - downX)
                if (!moved && abs(dist) < 3f * d) return true
                if (!moved) {
                    moved = true
                    onBegin?.invoke()
                }
                val v = if (log && min > 0f && max > min) {
                    val f = (frac(startVal) + dist / (160f * d)).coerceIn(0f, 1f)
                    (min * (max / min).pow(f)).coerceIn(min, max)
                } else {
                    (startVal + dist / (160f * d) * (max - min)).coerceIn(min, max)
                }
                value = v
                shown = frac(v)
                invalidate()
                onValue?.invoke(v)
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                animatePress(0f)
                if (e.actionMasked == MotionEvent.ACTION_UP && !moved) {
                    val now = System.currentTimeMillis()
                    if (now - lastTap < 320) {
                        onBegin?.invoke()
                        onValue?.invoke(def)
                        lastTap = 0L
                    } else {
                        lastTap = now
                    }
                }
                return true
            }
        }
        return super.onTouchEvent(e)
    }
}

// ---- number box with up and down arrows ----

class ValueBox(ctx: Context, private val def: ParamDef) : FrameLayout(ctx) {
    var onBegin: (() -> Unit)? = null
    var onValue: ((Float) -> Unit)? = null
    private var cur = def.def
    private val edit = EditText(ctx)

    init {
        background = roundBg(C.BG, 4f, ctx, C.LINE)
        edit.apply {
            background = null
            setTextColor(C.TEXT)
            textSize = 12f
            setSingleLine()
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL or InputType.TYPE_NUMBER_FLAG_SIGNED
            imeOptions = EditorInfo.IME_ACTION_DONE
            gravity = Gravity.CENTER_VERTICAL or Gravity.START
            setPadding(ctx.dpi(8f), 0, ctx.dpi(20f), 0)
            setText(def.text(cur))
            setOnEditorActionListener { _, id, _ ->
                if (id == EditorInfo.IME_ACTION_DONE) {
                    commit()
                    clearFocus()
                    (ctx.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager)
                        .hideSoftInputFromWindow(windowToken, 0)
                    true
                } else false
            }
            setOnFocusChangeListener { _, has ->
                if (has) selectAll() else commit()
            }
        }
        addView(edit, LayoutParams(MATCH, MATCH))
        val col = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        fun arrow(s: String, dir: Int): TextView = TextView(ctx).apply {
            text = s
            textSize = 7f
            setTextColor(C.DIM)
            gravity = Gravity.CENTER
            setOnClickListener { stepBy(dir) }
        }
        col.addView(arrow("▲", 1), LinearLayout.LayoutParams(ctx.dpi(18f), 0, 1f))
        col.addView(arrow("▼", -1), LinearLayout.LayoutParams(ctx.dpi(18f), 0, 1f))
        addView(col, LayoutParams(ctx.dpi(18f), MATCH, Gravity.END))
    }

    private fun stepBy(dir: Int) {
        edit.clearFocus()
        if (def.log) {
            // A log value steps by a semitone, so the arrows are useful from the bottom of the range to the top.
            val q = 10f.pow(def.decimals)
            val unit = 1f / q
            var nv = Math.round(cur * (if (dir > 0) 1.0595f else 1f / 1.0595f) * q) / q
            if (nv == cur) nv += dir * unit
            applyValue(nv)
        } else {
            applyValue(cur + dir * (if (def.step > 0f) def.step else 1f))
        }
    }

    private fun commit() {
        val m = Regex("-?\\d+(\\.\\d+)?").find(edit.text.toString())
        if (m == null) {
            edit.setText(def.text(cur))
            return
        }
        val v = m.value.toFloatOrNull() ?: cur
        if (v != cur) applyValue(v) else edit.setText(def.text(cur))
    }

    private fun applyValue(v: Float) {
        onBegin?.invoke()
        val nv = v.coerceIn(def.min, def.max)
        cur = nv
        edit.setText(def.text(nv))
        onValue?.invoke(nv)
    }

    fun setValue(v: Float) {
        cur = v
        if (!edit.hasFocus()) edit.setText(def.text(v))
    }
}

// ---- a knob with its label and number box ----

class ParamControl(
    ctx: Context, private val fx: RtEffect, private val def: ParamDef, style: Int, private val hooks: FxHooks
) : LinearLayout(ctx) {
    companion object {
        const val BIG = 0
        const val SMALL_V = 1
        const val SMALL_H = 2
    }

    private val knob = KnobView(ctx, if (style == BIG) 50 else 32)
    private val box = ValueBox(ctx, def)

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        knob.min = def.min
        knob.max = def.max
        knob.def = def.def
        knob.log = def.log
        knob.onBegin = { hooks.begin() }
        knob.onValue = { v -> commit(v, true) }
        box.onBegin = { hooks.begin() }
        box.onValue = { v -> commit(v, false) }
        val label = TextView(ctx).apply {
            text = def.label
            textSize = 12f
            setTextColor(C.TEXT)
            gravity = Gravity.CENTER
            if (style == BIG) setSingleLine()
        }
        val longUnit = def.unit == "semitones" || def.unit == "bands" || def.unit == "octaves"
        val boxW = if (longUnit) 120f else if (style == BIG) 70f else 64f
        if (style == SMALL_H) {
            addView(label, LayoutParams(WRAP, WRAP).apply { gravity = Gravity.START })
            val row = LinearLayout(ctx).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            row.addView(knob, LayoutParams(ctx.dpi(32f), ctx.dpi(32f)))
            row.addView(box, LayoutParams(ctx.dpi(boxW), ctx.dpi(28f)).apply { marginStart = ctx.dpi(8f) })
            addView(row, LayoutParams(WRAP, WRAP).apply { topMargin = ctx.dpi(4f) })
        } else if (style == SMALL_V) {
            addView(label, LayoutParams(WRAP, WRAP))
            addView(knob, LayoutParams(ctx.dpi(32f), ctx.dpi(32f)).apply { topMargin = ctx.dpi(6f) })
            addView(box, LayoutParams(ctx.dpi(boxW), ctx.dpi(28f)).apply { topMargin = ctx.dpi(6f) })
        } else {
            addView(knob, LayoutParams(ctx.dpi(50f), ctx.dpi(50f)))
            addView(label, LayoutParams(WRAP, WRAP).apply { topMargin = ctx.dpi(6f) })
            addView(box, LayoutParams(ctx.dpi(boxW), ctx.dpi(28f)).apply { topMargin = ctx.dpi(6f) })
        }
        refresh(false)
    }

    private fun snap(v: Float): Float {
        val st = if (def.step > 0f) def.step else 1f
        return (Math.round(v / st) * st).coerceIn(def.min, def.max)
    }

    private fun commit(v: Float, fromKnob: Boolean) {
        val nv = snap(v)
        fx.set(def.key, nv)
        box.setValue(nv)
        if (!fromKnob) knob.setValue(nv, true)
        hooks.changed()
    }

    fun refresh(animate: Boolean = true) {
        val v = fx.get(def.key)
        knob.setValue(v, animate)
        box.setValue(v)
    }
}

class ToggleControl(ctx: Context, private val fx: RtEffect, private val def: ParamDef, private val hooks: FxHooks) : CheckBox(ctx) {
    init {
        text = def.label
        textSize = 12f
        setTextColor(C.TEXT)
        buttonTintList = ColorStateList.valueOf(FX_PURPLE)
        isChecked = fx.get(def.key) >= 0.5f
        setOnCheckedChangeListener { _, on ->
            if ((fx.get(def.key) >= 0.5f) != on) {
                hooks.begin()
                fx.set(def.key, if (on) 1f else 0f)
                hooks.changed()
            }
        }
    }

    fun refresh() {
        val on = fx.get(def.key) >= 0.5f
        if (isChecked != on) isChecked = on
    }
}

// ---- level graph for the compressor and the limiter ----

class FxGraph(ctx: Context, private val fx: DynEffect) : View(ctx) {
    var showIn = true
    var showOut = true
    var showComp = true
    /** Level range shown, in dB, and the number of vertical grid columns. */
    var range = 12f
    var cols = 4
    /**
     * While nothing is feeding the effect (playback stopped, or the effect is switched off) the graph shows a
     * preview instead: the audio around the playhead run through the effect. previewKey says when the preview
     * is out of date, previewBuild makes a new one.
     */
    var previewKey: (() -> Long)? = null
    var previewBuild: (() -> DynEffect?)? = null

    private val d = resources.displayMetrics.density
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private var mIn = 0f
    private var mOut = 0f
    private var preview: DynEffect? = null
    private var lastKey = Long.MIN_VALUE
    private var lastBuild = 0L
    private var seenPos = -1
    private var liveUntil = 0L

    private fun dbOf(v: Float): Float = 20f * log10(max(v, 1e-5f))

    private fun frac(v: Float): Float = (1f + dbOf(v) / range).coerceIn(0f, 1f)

    override fun onMeasure(w: Int, h: Int) {
        setMeasuredDimension(MeasureSpec.getSize(w), MeasureSpec.getSize(h))
    }

    /** The effect itself while audio is flowing through it, otherwise the preview. */
    private fun source(): DynEffect {
        val now = SystemClock.uptimeMillis()
        val pos = fx.histPos
        if (pos != seenPos) {
            seenPos = pos
            liveUntil = now + 250L
        }
        if (now < liveUntil) return fx
        val key = previewKey?.invoke() ?: return fx
        if (key != lastKey && now - lastBuild >= 90L) {
            preview = try { previewBuild?.invoke() } catch (e: Exception) { null }
            lastKey = key
            lastBuild = now
        }
        return preview ?: fx
    }

    override fun onDraw(c: Canvas) {
        val src = source()
        val w = width.toFloat()
        val h = height.toFloat()
        val mw = 46f * d
        val gw = w - mw
        p.style = Paint.Style.FILL
        p.color = 0xFF2C2A52.toInt()
        c.drawRect(0f, 0f, gw, h, p)
        p.color = 0xFF3C3A66.toInt()
        for (i in 1 until cols) c.drawRect(gw * i / cols - 0.5f * d, 0f, gw * i / cols + 0.5f * d, h, p)
        for (i in 1..3) c.drawRect(0f, h * i / 4f - 0.5f * d, gw, h * i / 4f + 0.5f * d, p)
        val n = src.histN
        val pos = src.histPos
        fun at(arr: FloatArray, k: Int): Float = arr[(((pos - n + k) % n) + n) % n]
        fun x(k: Int) = gw * k / (n - 1).toFloat()
        if (showComp) {
            path.reset()
            path.moveTo(0f, 0f)
            for (k in 0 until n) path.lineTo(x(k), (at(src.histGr, k) / range).coerceIn(0f, 1f) * h)
            path.lineTo(gw, 0f)
            path.close()
            p.style = Paint.Style.FILL
            p.color = 0x99FF7043.toInt()
            c.drawPath(path, p)
        }
        if (showOut) {
            path.reset()
            path.moveTo(0f, h)
            for (k in 0 until n) path.lineTo(x(k), (1f - frac(at(src.histOut, k))) * h)
            path.lineTo(gw, h)
            path.close()
            p.style = Paint.Style.FILL
            p.color = 0x808A6CF2.toInt()
            c.drawPath(path, p)
            path.reset()
            for (k in 0 until n) {
                val y = (1f - frac(at(src.histOut, k))) * h
                if (k == 0) path.moveTo(x(k), y) else path.lineTo(x(k), y)
            }
            p.style = Paint.Style.STROKE
            p.strokeWidth = 1.5f * d
            p.color = 0xFFA78BFA.toInt()
            c.drawPath(path, p)
        }
        if (showIn) {
            path.reset()
            for (k in 0 until n) {
                val y = (1f - frac(at(src.histIn, k))) * h
                if (k == 0) path.moveTo(x(k), y) else path.lineTo(x(k), y)
            }
            p.style = Paint.Style.STROKE
            p.strokeWidth = 1.5f * d
            p.color = 0xFFD0D6E8.toInt()
            c.drawPath(path, p)
        }
        // meters
        val lastIn = frac(at(src.histIn, n - 1))
        val lastOut = frac(at(src.histOut, n - 1))
        mIn = if (lastIn > mIn) lastIn else mIn * 0.9f
        mOut = if (lastOut > mOut) lastOut else mOut * 0.9f
        val bw = 6f * d
        val bx = gw + 8f * d
        p.style = Paint.Style.FILL
        for (k in 0..1) {
            val x0 = bx + k * (bw + 3f * d)
            p.color = C.LINE
            c.drawRect(x0, 0f, x0 + bw, h, p)
            val f = if (k == 0) mIn else mOut
            p.color = if (f > 0.97f) 0xFFFF4D6A.toInt() else if (f > 0.75f) 0xFFFFCF80.toInt() else 0xFF7FDCB4.toInt()
            c.drawRect(x0, h * (1f - f), x0 + bw, h, p)
        }
        p.color = C.DIM
        p.textSize = 10f * d
        p.textAlign = Paint.Align.LEFT
        for (i in 0..4) {
            val label = if (i == 0) "0" else "-" + Math.round(i * range / 4f)
            val y = h * i / 4f
            c.drawText(label, bx + 2f * (bw + 3f * d) + 2f * d, (if (i == 0) y + 9f * d else if (i == 4) y - 1f * d else y + 4f * d), p)
        }
        if (isAttachedToWindow) postInvalidateOnAnimation()
    }
}

// ---- compressor transfer curve ----

class FxCurve(ctx: Context, private val fx: CompressorFx) : View(ctx) {
    private val d = resources.displayMetrics.density
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()

    override fun onDraw(c: Canvas) {
        val topM = 16f * d
        val rightM = 30f * d
        val x1 = width - rightM
        val y0 = topM
        val y1 = height.toFloat()
        p.style = Paint.Style.FILL
        p.color = 0xFF2C2A52.toInt()
        c.drawRect(0f, y0, x1, y1, p)
        p.color = 0xFF3C3A66.toInt()
        for (i in 1 until 6) {
            c.drawRect(x1 * i / 6f - 0.5f * d, y0, x1 * i / 6f + 0.5f * d, y1, p)
            val y = y0 + (y1 - y0) * i / 6f
            c.drawRect(0f, y - 0.5f * d, x1, y + 0.5f * d, p)
        }
        p.color = C.DIM
        p.textSize = 10f * d
        p.textAlign = Paint.Align.CENTER
        for (i in 0..6) {
            val v = -36 + i * 6
            c.drawText(v.toString(), (x1 * i / 6f).coerceIn(10f * d, x1 + 6f * d), 11f * d, p)
        }
        p.textAlign = Paint.Align.LEFT
        for (i in 0..6) {
            val y = y0 + (y1 - y0) * i / 6f
            val v = -i * 6
            c.drawText(v.toString(), x1 + 6f * d, (if (i == 0) y + 9f * d else if (i == 6) y - 1f * d else y + 4f * d), p)
        }
        val n = 120
        path.reset()
        for (k in 0..n) {
            val inDb = -36f + 36f * k / n
            val out = fx.curve(inDb).coerceIn(-36f, 0f)
            val x = x1 * k / n
            val y = y0 + (y1 - y0) * (-out / 36f)
            if (k == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        p.style = Paint.Style.STROKE
        p.strokeWidth = 1.6f * d
        p.color = 0xFF4AA3DF.toInt()
        c.drawPath(path, p)
        path.lineTo(x1, y1)
        path.lineTo(0f, y1)
        path.close()
        p.style = Paint.Style.FILL
        p.color = 0x444AA3DF
        c.drawPath(path, p)
        if (isAttachedToWindow) postInvalidateOnAnimation()
    }
}

// ---- floating effect window ----

class FxWindow(
    private val ctx: Context,
    private val host: FrameLayout,
    val fx: RtEffect,
    title: String,
    outerHooks: FxHooks,
    private val alive: () -> Boolean,
    private val previewKey: ((DynEffect) -> Long)? = null,
    private val previewBuild: ((DynEffect) -> DynEffect?)? = null,
    private val onClosed: (FxWindow) -> Unit
) {
    val view: LinearLayout = object : LinearLayout(ctx) {
        override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
            if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
                corner = cornerAt(ev.x, ev.y)
                if (corner != 0) return true
            }
            return super.onInterceptTouchEvent(ev)
        }

        override fun onTouchEvent(e: MotionEvent): Boolean =
            if (corner != 0) cornerTouch(e) else super.onTouchEvent(e)
    }
    private val controls = ArrayList<ParamControl>()
    private val toggles = ArrayList<ToggleControl>()
    private lateinit var powerBtn: ImageView
    private lateinit var undoBtn: ImageView
    private lateinit var saveBtn: ImageView
    private lateinit var trashBtn: ImageView
    private lateinit var presetText: TextView
    private val menus = DeskMenus(ctx)
    private var closing = false
    /** The window's size as a multiple of its natural size. Set with the corner grip and remembered per effect type. */
    private var userScale = ctx.getSharedPreferences("fxwin", Context.MODE_PRIVATE)
        .getFloat("scale_" + fx.type, 1f).coerceIn(FX_MIN_SCALE, FX_MAX_SCALE)
    private val hooks = FxHooks(outerHooks.begin) {
        outerHooks.changed()
        updateHeader()
    }

    fun isAlive(): Boolean = alive()

    init {
        view.orientation = LinearLayout.VERTICAL
        view.background = roundBg(FX_WIN, 10f, ctx, C.m(0xFF3A4152.toInt()))
        view.elevation = ctx.dpi(18f).toFloat()
        if (fx.type == RtFx.BASS) view.minimumWidth = ctx.dpi(14f + 320f + 14f + 2f)
        view.addView(titleBar(title), LinearLayout.LayoutParams(MATCH, ctx.dpi(34f)))
        val body = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ctx.dpi(14f), ctx.dpi(12f), ctx.dpi(14f), ctx.dpi(2f))
        }
        body.addView(headerRow(), LinearLayout.LayoutParams(MATCH, ctx.dpi(34f)))
        body.addView(content(), LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = ctx.dpi(14f) })
        view.addView(body, LinearLayout.LayoutParams(WRAP, WRAP))
        view.addView(footer(), LinearLayout.LayoutParams(MATCH, ctx.dpi(18f)))
        host.addView(view, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.CENTER))
        // Scaling grows the window from its top left corner, so the grip stays under the finger.
        view.pivotX = 0f
        view.pivotY = 0f
        view.alpha = 0f
        view.scaleX = userScale * 0.92f
        view.scaleY = userScale * 0.92f
        centerWhenMeasured()
        view.animate().alpha(1f).scaleX(userScale).scaleY(userScale).setDuration(200).setInterpolator(OvershootInterpolator(1.6f)).start()
        updateHeader()
    }

    private fun applyScale(s: Float) {
        userScale = s
        view.animate().cancel()
        view.scaleX = s
        view.scaleY = s
    }

    /**
     * Once measured, shrinks the window so it fits inside the host (phones are shorter than the
     * natural size of the big effect windows), then centres it by its scaled size.
     */
    private fun centerWhenMeasured() {
        view.addOnLayoutChangeListener(object : View.OnLayoutChangeListener {
            override fun onLayoutChange(v: View, l: Int, t: Int, r: Int, b: Int, oldL: Int, oldT: Int, oldR: Int, oldB: Int) {
                if (r - l <= 0 || host.width <= 0 || host.height <= 0) return
                view.removeOnLayoutChangeListener(this)
                val margin = ctx.dpi(8f)
                val fit = min((host.width - margin) / view.width.toFloat(), (host.height - margin) / view.height.toFloat())
                if (fit < userScale) {
                    userScale = fit.coerceAtLeast(FX_MIN_SCALE)
                    // The opening animation was started for the natural size. Cancelling it leaves the window
                    // part way through its fade, so set it fully visible at the fitted size.
                    view.animate().cancel()
                    view.alpha = 1f
                    view.scaleX = userScale
                    view.scaleY = userScale
                }
                view.translationX = max(0f, (host.width - view.width * userScale) / 2f) - view.left
                view.translationY = max(0f, (host.height - view.height * userScale) / 2f) - view.top
            }
        })
    }

    // Corner scaling. corner is 0 for none, 1 top left, 2 top right, 3 bottom left, 4 bottom right.
    private var corner = 0
    private var cStart = 1f
    private var cMax = FX_MAX_SCALE
    private var cAx = 0f
    private var cAy = 0f
    private var cTx = 0f
    private var cTy = 0f
    private var cMoved = false
    private var cLastTap = 0L
    private val cHost = IntArray(2)

    /** Which corner of the window a touch is in (in the window's own pixels), or 0. */
    private fun cornerAt(x: Float, y: Float): Int {
        val w = view.width.toFloat()
        val h = view.height.toFloat()
        val zb = ctx.dpi(30f) / userScale
        // The top zones stay small so the close button next to the top right corner still taps.
        val zt = ctx.dpi(14f) / userScale
        return when {
            y < zt && x < zt -> 1
            y < zt && x > w - zt -> 2
            y > h - zb && x < zb -> 3
            y > h - zb && x > w - zb -> 4
            else -> 0
        }
    }

    /** Scales from the dragged corner while the opposite corner stays where it is. */
    private fun cornerTouch(e: MotionEvent): Boolean {
        val d = ctx.resources.displayMetrics.density
        val w = view.width.toFloat()
        val h = view.height.toFloat()
        val leftSide = corner == 1 || corner == 3
        val topSide = corner == 1 || corner == 2
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                view.parent?.requestDisallowInterceptTouchEvent(true)
                bringFront()
                view.animate().cancel()
                host.getLocationOnScreen(cHost)
                cStart = userScale
                cTx = view.translationX
                cTy = view.translationY
                cMoved = false
                // The anchor is the corner opposite the one being dragged.
                cAx = if (leftSide) view.left + cTx + w * cStart else view.left + cTx
                cAy = if (topSide) view.top + cTy + h * cStart else view.top + cTy
                // Never grow past the edge of the screen.
                val roomX = if (leftSide) cAx else host.width - cAx
                val roomY = if (topSide) cAy else host.height - cAy
                cMax = min(FX_MAX_SCALE, min(roomX / w, roomY / h)).coerceAtLeast(FX_MIN_SCALE)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val px = e.rawX - cHost[0]
                val py = e.rawY - cHost[1]
                val s = ((abs(px - cAx) / w + abs(py - cAy) / h) / 2f).coerceIn(FX_MIN_SCALE, cMax)
                if (!cMoved && abs(s - cStart) * w < 3f * d) return true
                cMoved = true
                applyScale(s)
                if (leftSide) view.translationX = cAx - view.left - w * s
                if (topSide) view.translationY = cAy - view.top - h * s
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (e.actionMasked == MotionEvent.ACTION_UP && !cMoved && corner == 4) {
                    // Double tap the bottom right grip to go back to normal size.
                    val now = System.currentTimeMillis()
                    if (now - cLastTap < 320L) {
                        applyScale(min(1f, cMax).coerceAtLeast(FX_MIN_SCALE))
                        cLastTap = 0L
                    } else {
                        cLastTap = now
                    }
                }
                ctx.getSharedPreferences("fxwin", Context.MODE_PRIVATE).edit()
                    .putFloat("scale_" + fx.type, userScale).apply()
                corner = 0
                return true
            }
        }
        return true
    }

    /** The bottom strip with the grip in its right corner. Any corner of the window scales it, double tap the grip to reset. */
    private fun footer(): View {
        val bar = LinearLayout(ctx).apply { gravity = Gravity.END or Gravity.CENTER_VERTICAL }
        val d = ctx.resources.displayMetrics.density
        val grip = object : View(ctx) {
            private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0xFF8A93A6.toInt()
                strokeWidth = 1.5f * d
                strokeCap = Paint.Cap.ROUND
            }

            override fun onDraw(c: Canvas) {
                val w = width.toFloat()
                val h = height.toFloat()
                for (i in 1..3) {
                    val o = i * 4f * d
                    c.drawLine(w - 4f * d, h - 4f * d - o, w - 4f * d - o, h - 4f * d, p)
                }
            }
        }
        bar.addView(grip, LinearLayout.LayoutParams(ctx.dpi(30f), MATCH).apply { marginEnd = ctx.dpi(6f) })
        return bar
    }

    fun bringFront() {
        view.bringToFront()
    }

    /** A small shake that points at a window that is already open. */
    fun pulse() {
        bringFront()
        view.animate().scaleX(userScale * 1.03f).scaleY(userScale * 1.03f).setDuration(110).withEndAction {
            view.animate().scaleX(userScale).scaleY(userScale).setDuration(160).setInterpolator(OvershootInterpolator(3f)).start()
        }.start()
    }

    fun refreshAll() {
        for (c in controls) c.refresh()
        for (t in toggles) t.refresh()
        updateHeader()
    }

    fun updateHeader() {
        powerBtn.background = roundBg(if (fx.enabled) FX_PURPLE else C.BG, 6f, ctx, if (fx.enabled) 0 else C.LINE)
        val name = currentPresetName()
        presetText.text = name ?: if (fx.isDefault) "Default preset" else "Custom"
        // Only the bin depends on state: it needs a saved preset to delete.
        trashBtn.setColorFilter(if (name != null) C.TEXT else FX_OFF)
    }

    /** The saved preset whose values match the knobs right now, if any. */
    private fun currentPresetName(): String? =
        FxPresets.list(ctx, fx.type).firstOrNull { (_, v) -> v.size == fx.values.size && v.indices.all { v[it] == fx.values[it] } }?.first

    private fun resetToDefault() {
        if (fx.isDefault) return
        hooks.begin()
        fx.resetValues()
        refreshAll()
        hooks.changed()
    }

    private fun applyValues(v: FloatArray) {
        hooks.begin()
        for (i in v.indices) if (i < fx.values.size) fx.setAt(i, v[i])
        refreshAll()
        hooks.changed()
    }

    private fun showPresetMenu(anchor: View) {
        val saved = FxPresets.list(ctx, fx.type)
        val now = currentPresetName()
        menus.show(anchor, buildMenu {
            item("Default preset", checked = now == null && fx.isDefault) { resetToDefault() }
            if (saved.isNotEmpty()) sep()
            for ((n, v) in saved) item(n, checked = n == now) { applyValues(v) }
        })
    }

    private fun showMoreMenu(anchor: View) {
        menus.show(anchor, buildMenu {
            item("Save preset…") { askPresetName() }
            item("Reset to default") { resetToDefault() }
            item("Delete preset", enabled = currentPresetName() != null) {
                deletePreset()
            }
        })
    }

    private fun deletePreset() {
        currentPresetName()?.let { FxPresets.delete(ctx, fx.type, it); updateHeader() }
    }

    private fun askPresetName() {
        val input = EditText(dialogContext(ctx)).apply {
            setSingleLine()
            setText(currentPresetName() ?: "")
            hint = "Preset name"
        }
        dlgBuilder(ctx)
            .setTitle("Save preset")
            .setView(input)
            .setPositiveButton("Save") { _, _ ->
                val n = input.text.toString().trim()
                if (n.isNotEmpty()) {
                    FxPresets.save(ctx, fx.type, n, fx.values.copyOf())
                    updateHeader()
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    fun close() {
        if (closing) return
        closing = true
        onClosed(this)
        view.animate().alpha(0f).scaleX(userScale * 0.94f).scaleY(userScale * 0.94f).setDuration(140).withEndAction {
            host.removeView(view)
        }.start()
    }

    private fun titleBar(title: String): View {
        val bar = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = GradientDrawable().apply {
                setColor(FX_TITLE)
                val r = ctx.dpi(10f).toFloat()
                cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
            }
            setPadding(ctx.dpi(10f), 0, ctx.dpi(4f), 0)
        }
        bar.addView(ImageView(ctx).apply {
            setImageResource(R.drawable.ic_fx)
            setColorFilter(0xFFF06A9C.toInt())
        }, LinearLayout.LayoutParams(ctx.dpi(14f), ctx.dpi(14f)))
        bar.addView(TextView(ctx).apply {
            text = title
            textSize = 12f
            setTextColor(C.TEXT)
            setSingleLine()
            ellipsize = android.text.TextUtils.TruncateAt.END
        }, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = ctx.dpi(8f) })
        val x = ImageView(ctx).apply {
            setImageResource(R.drawable.ic_x)
            setColorFilter(C.TEXT)
            val pd = ctx.dpi(9f)
            setPadding(pd, pd, pd, pd)
            setOnClickListener { close() }
            pressAnim()
        }
        bar.addView(x, LinearLayout.LayoutParams(ctx.dpi(34f), ctx.dpi(34f)))
        var sx = 0f
        var sy = 0f
        var tx = 0f
        var ty = 0f
        bar.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    bringFront()
                    sx = e.rawX
                    sy = e.rawY
                    tx = view.translationX
                    ty = view.translationY
                    view.animate().scaleX(userScale * 1.01f).scaleY(userScale * 1.01f).setDuration(100).start()
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    var nx = tx + (e.rawX - sx)
                    var ny = ty + (e.rawY - sy)
                    val left = view.left + nx
                    val top = view.top + ny
                    val keep = ctx.dpi(60f).toFloat()
                    val sw = view.width * userScale
                    if (left < keep - sw) nx += keep - sw - left
                    if (left > host.width - keep) nx -= left - (host.width - keep)
                    if (top < 0f) ny -= top
                    if (top > host.height - keep) ny -= top - (host.height - keep)
                    view.translationX = nx
                    view.translationY = ny
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    view.animate().scaleX(userScale).scaleY(userScale).setDuration(120).start()
                    true
                }
                else -> false
            }
        }
        return bar
    }

    private fun headerRow(): View {
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        powerBtn = ImageView(ctx).apply {
            setImageResource(R.drawable.ic_power)
            setColorFilter(0xFFFFFFFF.toInt())
            val pd = ctx.dpi(8f)
            setPadding(pd, pd, pd, pd)
            setOnClickListener {
                hooks.begin()
                fx.enabled = !fx.enabled
                hooks.changed()
            }
            pressAnim()
        }
        row.addView(powerBtn, LinearLayout.LayoutParams(ctx.dpi(32f), ctx.dpi(32f)))
        val preset = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = roundBg(C.m(0xFF262B37.toInt()), 5f, ctx, C.m(0xFF343B4A.toInt()))
            setPadding(ctx.dpi(10f), 0, ctx.dpi(8f), 0)
            setOnClickListener { showPresetMenu(this) }
            pressAnim()
        }
        presetText = TextView(ctx).apply {
            text = "Default preset"
            textSize = 12f
            setTextColor(C.TEXT)
            setSingleLine()
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        preset.addView(presetText, LinearLayout.LayoutParams(0, WRAP, 1f))
        preset.addView(TextView(ctx).apply {
            text = "▾"
            textSize = 10f
            setTextColor(C.TEXT)
        })
        row.addView(preset, LinearLayout.LayoutParams(0, ctx.dpi(32f), 1f).apply { marginStart = ctx.dpi(8f) })
        fun small(res: Int): ImageView = ImageView(ctx).apply {
            setImageResource(res)
            setColorFilter(C.TEXT)
            val pd = ctx.dpi(8f)
            setPadding(pd, pd, pd, pd)
            background = roundBg(C.m(0xFF303644.toInt()), 5f, ctx)
            pressAnim()
        }
        saveBtn = small(R.drawable.ic_save).apply { setOnClickListener { askPresetName() } }
        row.addView(saveBtn, LinearLayout.LayoutParams(ctx.dpi(32f), ctx.dpi(32f)).apply { marginStart = ctx.dpi(8f) })
        undoBtn = small(R.drawable.ic_reset).apply { setOnClickListener { resetToDefault() } }
        row.addView(undoBtn, LinearLayout.LayoutParams(ctx.dpi(32f), ctx.dpi(32f)).apply { marginStart = ctx.dpi(4f) })
        trashBtn = small(R.drawable.ic_trash).apply {
            setOnClickListener { deletePreset() }
        }
        row.addView(trashBtn, LinearLayout.LayoutParams(ctx.dpi(32f), ctx.dpi(32f)).apply { marginStart = ctx.dpi(4f) })
        row.addView(TextView(ctx).apply {
            text = "···"
            textSize = 14f
            setTextColor(C.TEXT)
            gravity = Gravity.CENTER
            background = roundBg(C.m(0xFF303644.toInt()), 5f, ctx)
            setOnClickListener { showMoreMenu(this) }
            pressAnim()
        }, LinearLayout.LayoutParams(ctx.dpi(32f), ctx.dpi(32f)).apply { marginStart = ctx.dpi(4f) })
        return row
    }

    // ---- bodies ----

    private fun group(vararg kids: View): LinearLayout {
        val g = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = roundBg(FX_GROUP, 6f, ctx, C.m(0xFF343B4A.toInt()))
            setPadding(ctx.dpi(16f), ctx.dpi(14f), ctx.dpi(16f), ctx.dpi(14f))
        }
        for ((i, k) in kids.withIndex()) {
            g.addView(k, LinearLayout.LayoutParams(WRAP, WRAP).apply { if (i > 0) marginStart = ctx.dpi(18f) })
        }
        return g
    }

    private fun pc(key: String, style: Int): ParamControl {
        val def = fx.defs[fx.indexOf(key)]
        val c = ParamControl(ctx, fx, def, style, hooks)
        controls.add(c)
        return c
    }

    private fun tg(key: String): ToggleControl {
        val t = ToggleControl(ctx, fx, fx.defs[fx.indexOf(key)], hooks)
        toggles.add(t)
        return t
    }

    private fun vbar(): View = View(ctx).apply { setBackgroundColor(C.m(0xFF3A4152.toInt())) }

    private fun content(): View = when (fx.type) {
        RtFx.BASS -> withViz(bassBody(), 320f)
        RtFx.REV -> withViz(reverbBody(), 440f)
        RtFx.LIM -> dynBody(listOf("threshold", "output"), listOf("lookahead", "knee", "release"))
        RtFx.EQ -> eqBody()
        RtFx.DELAY -> withViz(simpleBody(listOf("time", "feedback", "tone", "mix"), "pingpong"), 320f)
        RtFx.FILT -> withViz(simpleBody(listOf("hp", "lp", "res"), "steep"), 320f)
        RtFx.GATE -> dynBody(listOf("threshold", "floor"), listOf("attack", "hold", "release"), 48f)
        RtFx.ANALYZER -> analyzerBody()
        else -> compBody()
    }

    private fun withViz(body: View, widthDp: Float): View = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        addView(LiveViz(ctx, fx), LinearLayout.LayoutParams(ctx.dpi(widthDp), ctx.dpi(130f)))
        addView(body, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = ctx.dpi(10f) })
    }

    private fun bassBody(): View {
        // Every width here is set outright. Letting the row work out its own width left the Output group
        // squeezed and clipped, so the groups get the room their knobs and value boxes need.
        val g1 = ctx.dpi(190f) // 16 + 70 + 18 + 70 + 16
        val g2 = ctx.dpi(120f)
        val gap = ctx.dpi(10f)
        val col = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false
        }
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            clipChildren = false
            clipToPadding = false
        }
        row.addView(group(pc("bass", ParamControl.BIG), pc("treble", ParamControl.BIG)), LinearLayout.LayoutParams(g1, WRAP))
        row.addView(
            group(pc("output", ParamControl.BIG)).apply { gravity = Gravity.CENTER },
            LinearLayout.LayoutParams(g2, MATCH).apply { marginStart = gap }
        )
        col.addView(row, LinearLayout.LayoutParams(g1 + gap + g2, WRAP))
        col.addView(tg("auto"), LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = ctx.dpi(12f) })
        return col
    }

    private fun reverbBody(): View {
        val row = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
        val left = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = roundBg(FX_GROUP, 6f, ctx, C.m(0xFF343B4A.toInt()))
            setPadding(ctx.dpi(14f), ctx.dpi(14f), ctx.dpi(14f), ctx.dpi(14f))
        }
        val l1 = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
        l1.addView(pc("room", ParamControl.BIG))
        l1.addView(pc("width", ParamControl.BIG), LinearLayout.LayoutParams(WRAP, WRAP).apply { marginStart = ctx.dpi(14f) })
        left.addView(l1)
        left.addView(pc("predelay", ParamControl.BIG), LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = ctx.dpi(14f) })
        row.addView(left, LinearLayout.LayoutParams(WRAP, WRAP))
        val right = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ctx.dpi(14f), 0, 0, 0)
        }
        fun pair(a: String, b: String): View = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(pc(a, ParamControl.SMALL_H))
            addView(pc(b, ParamControl.SMALL_H), LinearLayout.LayoutParams(WRAP, WRAP).apply { marginStart = ctx.dpi(14f) })
        }
        right.addView(pair("damping", "reverb"))
        right.addView(pair("low", "high"), LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = ctx.dpi(12f) })
        right.addView(View(ctx).apply { setBackgroundColor(C.m(0xFF3A4152.toInt())) }, LinearLayout.LayoutParams(MATCH, ctx.dpi(1f)).apply { topMargin = ctx.dpi(12f) })
        right.addView(pair("wet", "dry"), LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = ctx.dpi(12f) })
        right.addView(tg("wetonly"), LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = ctx.dpi(8f) })
        row.addView(right, LinearLayout.LayoutParams(WRAP, WRAP))
        return row
    }

    private fun showRow(graph: FxGraph): View {
        val show = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        show.addView(TextView(ctx).apply {
            text = "Show:"
            textSize = 12f
            setTextColor(C.TEXT)
            typeface = Typeface.DEFAULT_BOLD
        })
        fun chk(label: String, on: (Boolean) -> Unit): CheckBox = CheckBox(ctx).apply {
            text = label
            textSize = 12f
            setTextColor(C.TEXT)
            buttonTintList = ColorStateList.valueOf(FX_PURPLE)
            isChecked = true
            setOnCheckedChangeListener { _, v -> on(v) }
        }
        show.addView(chk("Input") { graph.showIn = it }, LinearLayout.LayoutParams(WRAP, WRAP).apply { marginStart = ctx.dpi(12f) })
        show.addView(chk("Output") { graph.showOut = it }, LinearLayout.LayoutParams(WRAP, WRAP).apply { marginStart = ctx.dpi(8f) })
        show.addView(chk("Compression") { graph.showComp = it }, LinearLayout.LayoutParams(WRAP, WRAP).apply { marginStart = ctx.dpi(8f) })
        return show
    }

    private fun compBody(): View {
        val dyn = fx as CompressorFx
        val col = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        val graph = FxGraph(ctx, dyn).apply {
            range = 48f
            cols = 6
            usePreview(dyn)
        }
        col.addView(showRow(graph))
        col.addView(graph, LinearLayout.LayoutParams(ctx.dpi(640f), ctx.dpi(190f)).apply { topMargin = ctx.dpi(8f) })
        val g = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = roundBg(FX_GROUP, 6f, ctx, C.m(0xFF343B4A.toInt()))
            setPadding(ctx.dpi(16f), ctx.dpi(14f), ctx.dpi(16f), ctx.dpi(14f))
        }
        fun grid(a: String, b: String, c: String, d: String?): View {
            val v = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
            val r1 = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
            r1.addView(pc(a, ParamControl.SMALL_V))
            r1.addView(pc(b, ParamControl.SMALL_V), LinearLayout.LayoutParams(WRAP, WRAP).apply { marginStart = ctx.dpi(14f) })
            val r2 = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
            r2.addView(pc(c, ParamControl.SMALL_V))
            if (d != null) r2.addView(pc(d, ParamControl.SMALL_V), LinearLayout.LayoutParams(WRAP, WRAP).apply { marginStart = ctx.dpi(14f) })
            v.addView(r1)
            v.addView(r2, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = ctx.dpi(14f) })
            return v
        }
        g.addView(grid("attack", "release", "lookahead", null))
        g.addView(vbar(), LinearLayout.LayoutParams(ctx.dpi(1f), ctx.dpi(150f)).apply { marginStart = ctx.dpi(16f); marginEnd = ctx.dpi(16f) })
        g.addView(grid("threshold", "ratio", "knee", "makeup"))
        g.addView(FxCurve(ctx, dyn), LinearLayout.LayoutParams(ctx.dpi(240f), ctx.dpi(170f)).apply { marginStart = ctx.dpi(16f) })
        col.addView(g, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = ctx.dpi(12f) })
        return col
    }

    /** The graph asks the app for a preview while nothing plays through the effect. */
    private fun FxGraph.usePreview(d: DynEffect) {
        previewKey = this@FxWindow.previewKey?.let { f -> { f(d) } }
        previewBuild = this@FxWindow.previewBuild?.let { f -> { f(d) } }
    }

    /** One group of big knobs in a row, with an optional checkbox under it. */
    private fun simpleBody(keys: List<String>, toggleKey: String?): View {
        val col = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        col.addView(group(*keys.map { pc(it, ParamControl.BIG) }.toTypedArray()), LinearLayout.LayoutParams(WRAP, WRAP))
        if (toggleKey != null) col.addView(tg(toggleKey), LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = ctx.dpi(12f) })
        return col
    }

    /** The equalizer graph on top, then the knobs of the band that is selected, the output volume and a switch for the sound behind the curve. */
    private fun eqBody(): View {
        val eq = fx as EqFx
        val titles = arrayOf("Band 1  Low shelf", "Band 2  Bell", "Band 3  Bell", "Band 4  High shelf")
        val keys = arrayOf(arrayOf("lf", "lg"), arrayOf("m1f", "m1g", "m1q"), arrayOf("m2f", "m2g", "m2q"), arrayOf("hf", "hg"))
        fun band(i: Int): View {
            val box = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                background = roundBg(FX_GROUP, 6f, ctx, C.m(0xFF343B4A.toInt()))
                setPadding(ctx.dpi(12f), ctx.dpi(8f), ctx.dpi(12f), ctx.dpi(8f))
            }
            box.addView(TextView(ctx).apply {
                text = titles[i]
                textSize = 12f
                setTextColor(EqGraph.COLORS[i])
                typeface = Typeface.DEFAULT_BOLD
            })
            val row = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
            for ((k, key) in keys[i].withIndex()) {
                row.addView(pc(key, ParamControl.SMALL_V), LinearLayout.LayoutParams(WRAP, WRAP).apply { if (k > 0) marginStart = ctx.dpi(10f) })
            }
            box.addView(row, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = ctx.dpi(6f) })
            return box
        }
        // All four band boxes sit on top of each other, so the window keeps one size. Only the selected one shows.
        val boxes = ArrayList<View>()
        val holder = FrameLayout(ctx)
        for (i in 0 until 4) {
            val box = band(i)
            boxes.add(box)
            holder.addView(box, FrameLayout.LayoutParams(WRAP, WRAP))
        }
        fun select(i: Int) {
            for ((k, b) in boxes.withIndex()) b.visibility = if (k == i) View.VISIBLE else View.INVISIBLE
        }
        val graph = EqGraph(ctx, eq, { hooks.begin() }, { hooks.changed(); refreshAll() }, { select(it) })
        select(graph.selected)

        val col = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        col.addView(graph, LinearLayout.LayoutParams(ctx.dpi(440f), ctx.dpi(200f)))
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        row.addView(holder, LinearLayout.LayoutParams(WRAP, WRAP))
        row.addView(pc("out", ParamControl.SMALL_V), LinearLayout.LayoutParams(WRAP, WRAP).apply { marginStart = ctx.dpi(16f) })
        col.addView(row, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = ctx.dpi(10f) })
        col.addView(tg("spec"), LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = ctx.dpi(6f) })
        return col
    }

    /** The Analyzer window, with a Spectrum and a Scope tab, a freeze switch and the settings under them. */
    private fun analyzerBody(): View {
        val an = fx as AnalyzerFx
        val spec = SpectrumView(ctx, an)
        val scope = ScopeView(ctx, an).apply { visibility = View.GONE }
        val stack = FrameLayout(ctx)
        stack.addView(spec, FrameLayout.LayoutParams(ctx.dpi(440f), ctx.dpi(220f)))
        stack.addView(scope, FrameLayout.LayoutParams(ctx.dpi(440f), ctx.dpi(220f)))

        val tabs = ArrayList<TextView>()
        fun show(i: Int) {
            spec.visibility = if (i == 0) View.VISIBLE else View.GONE
            scope.visibility = if (i == 1) View.VISIBLE else View.GONE
            for ((k, t) in tabs.withIndex()) {
                t.setTextColor(if (k == i) C.ACC else C.DIM)
                t.typeface = if (k == i) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            }
        }
        fun tab(label: String, i: Int) = TextView(ctx).apply {
            text = label
            textSize = 13f
            setPadding(ctx.dpi(2f), ctx.dpi(6f), ctx.dpi(14f), ctx.dpi(6f))
            setOnClickListener { show(i) }
            tabs.add(this)
        }
        val top = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        top.addView(tab("Spectrum", 0), LinearLayout.LayoutParams(WRAP, WRAP))
        top.addView(tab("Scope", 1), LinearLayout.LayoutParams(WRAP, WRAP))
        top.addView(View(ctx), LinearLayout.LayoutParams(0, 1, 1f))
        val freeze = CheckBox(ctx).apply {
            text = "Freeze"
            textSize = 12f
            setTextColor(C.TEXT)
            buttonTintList = ColorStateList.valueOf(FX_PURPLE)
            setOnCheckedChangeListener { _, on ->
                spec.frozen = on
                scope.frozen = on
            }
        }
        top.addView(freeze, LinearLayout.LayoutParams(WRAP, WRAP))
        show(0)

        val col = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        col.addView(top, LinearLayout.LayoutParams(ctx.dpi(440f), WRAP))
        col.addView(stack, LinearLayout.LayoutParams(WRAP, WRAP))
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        row.addView(group(pc("smooth", ParamControl.SMALL_H), pc("tilt", ParamControl.SMALL_H)), LinearLayout.LayoutParams(WRAP, WRAP))
        val checks = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        checks.addView(tg("peak"))
        checks.addView(tg("log"))
        row.addView(checks, LinearLayout.LayoutParams(WRAP, WRAP).apply { marginStart = ctx.dpi(16f) })
        col.addView(row, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = ctx.dpi(10f) })
        return col
    }

    private fun dynBody(big: List<String>, small: List<String>, graphRange: Float = 12f): View {
        val dyn = fx as DynEffect
        val col = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        val graph = FxGraph(ctx, dyn).apply {
            range = graphRange
            usePreview(dyn)
        }
        col.addView(showRow(graph))
        col.addView(graph, LinearLayout.LayoutParams(ctx.dpi(440f), ctx.dpi(150f)).apply { topMargin = ctx.dpi(8f) })
        val g = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = roundBg(FX_GROUP, 6f, ctx, C.m(0xFF343B4A.toInt()))
            setPadding(ctx.dpi(16f), ctx.dpi(14f), ctx.dpi(16f), ctx.dpi(14f))
        }
        for ((i, k) in big.withIndex()) g.addView(pc(k, ParamControl.BIG), LinearLayout.LayoutParams(WRAP, WRAP).apply { if (i > 0) marginStart = ctx.dpi(16f) })
        g.addView(vbar(), LinearLayout.LayoutParams(ctx.dpi(1f), ctx.dpi(90f)).apply { marginStart = ctx.dpi(16f); marginEnd = ctx.dpi(16f) })
        for ((i, k) in small.withIndex()) g.addView(pc(k, ParamControl.SMALL_V), LinearLayout.LayoutParams(WRAP, WRAP).apply { if (i > 0) marginStart = ctx.dpi(12f) })
        col.addView(g, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = ctx.dpi(12f) })
        return col
    }
}

// ---- the Live effects side panel ----

class FxPanel(private val ctx: Context, private val project: Project, private val menus: DeskMenus) : LinearLayout(ctx) {
    var track: Track? = null
    var onClose: (() -> Unit)? = null
    var hooks: FxHooks = FxHooks({}, {})
    var onOpenEditor: ((RtEffect, String) -> Unit)? = null

    private var lastSig = 0
    private var justAdded: RtEffect? = null
    private val scrollCol = LinearLayout(ctx).apply { orientation = VERTICAL }
    private val masterCol = LinearLayout(ctx).apply { orientation = VERTICAL }

    init {
        orientation = VERTICAL
        setBackgroundColor(C.PANEL)
        val head = LinearLayout(ctx).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(ctx.dpi(10f), 0, ctx.dpi(2f), 0)
        }
        head.addView(TextView(ctx).apply {
            text = "Live effects"
            textSize = 13f
            setTextColor(C.TEXT)
        }, LayoutParams(0, WRAP, 1f))
        head.addView(ImageView(ctx).apply {
            setImageResource(R.drawable.ic_x)
            setColorFilter(C.TEXT)
            val pd = ctx.dpi(10f)
            setPadding(pd, pd, pd, pd)
            contentDescription = "Close"
            setOnClickListener { onClose?.invoke() }
            pressAnim()
        }, LayoutParams(ctx.dpi(40f), ctx.dpi(40f)))
        addView(head, LayoutParams(MATCH, ctx.dpi(40f)))
        addView(line())
        val scroll = ScrollView(ctx).apply { isVerticalScrollBarEnabled = false }
        scroll.addView(scrollCol, ViewGroup.LayoutParams(MATCH, WRAP))
        addView(scroll, LayoutParams(MATCH, 0, 1f))
        addView(line())
        addView(masterCol, LayoutParams(MATCH, WRAP))
    }

    private fun line(): View = View(ctx).apply {
        setBackgroundColor(C.LINE)
        layoutParams = LayoutParams(MATCH, 1)
    }

    private fun sig(): Int {
        var h = System.identityHashCode(track)
        h = h * 31 + (track?.name?.hashCode() ?: 0)
        h = h * 31 + (if (track?.fxOn == true) 1 else 0)
        for (e in track?.fx ?: emptyList<RtEffect>()) h = h * 31 + System.identityHashCode(e) * 2 + (if (e.enabled) 1 else 0)
        h = h * 31 + (if (project.masterFxOn) 1 else 0)
        for (e in project.masterFx) h = h * 31 + System.identityHashCode(e) * 2 + (if (e.enabled) 1 else 0)
        return h
    }

    /** Follows the selected track and redraws when the effect lists changed somewhere else (undo, editor power button). */
    fun sync(sel: Track?) {
        if (sel != null && sel !== track && sel in project.tracks) track = sel
        val cur = track
        if (cur == null || cur !in project.tracks) track = project.tracks.firstOrNull()
        if (sig() != lastSig) rebuild()
    }

    fun rebuild() {
        scrollCol.removeAllViews()
        masterCol.removeAllViews()
        val t = track
        if (t != null) {
            section(scrollCol, t.name, t.fxOn, { on ->
                hooks.begin()
                t.fxOn = on
                hooks.changed()
                rebuild()
            }, t.fx, t.name, true)
        } else {
            scrollCol.addView(TextView(ctx).apply {
                text = "Add a track to use live effects."
                textSize = 13f
                setTextColor(C.DIM)
                setPadding(ctx.dpi(14f), ctx.dpi(16f), ctx.dpi(14f), 0)
            })
        }
        section(masterCol, "Master", project.masterFxOn, { on ->
            project.masterFxOn = on
            hooks.changed()
            rebuild()
        }, project.masterFx, "Master", false)
        masterCol.setPadding(0, 0, 0, ctx.dpi(8f))
        lastSig = sig()
        justAdded = null
    }

    private fun powerButton(on: Boolean, sizeDp: Float, click: () -> Unit): ImageView = ImageView(ctx).apply {
        setImageResource(R.drawable.ic_power)
        setColorFilter(C.TEXT)
        val pd = ctx.dpi(sizeDp * 0.27f)
        setPadding(pd, pd, pd, pd)
        background = roundBg(if (on) FX_PURPLE else C.BG, 6f, ctx, if (on) 0 else C.LINE)
        setOnClickListener { click() }
        pressAnim()
    }

    private fun section(
        col: LinearLayout, name: String, on: Boolean, toggle: (Boolean) -> Unit,
        list: MutableList<RtEffect>, owner: String, hint: Boolean
    ) {
        val head = LinearLayout(ctx).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(ctx.dpi(4f), ctx.dpi(8f), ctx.dpi(10f), ctx.dpi(8f))
        }
        head.addView(powerButton(on, 30f) { toggle(!on) }, LayoutParams(ctx.dpi(30f), ctx.dpi(30f)))
        head.addView(TextView(ctx).apply {
            text = name
            textSize = 13f
            setTextColor(C.TEXT)
            setSingleLine()
            ellipsize = android.text.TextUtils.TruncateAt.END
        }, LayoutParams(0, WRAP, 1f).apply { marginStart = ctx.dpi(30f) })
        col.addView(head)
        if (col === scrollCol) col.addView(line())
        for ((i, e) in list.toList().withIndex()) {
            val row = effectRow(e, list, owner, i)
            col.addView(row, LayoutParams(MATCH, ctx.dpi(30f)).apply {
                topMargin = ctx.dpi(8f)
                marginStart = ctx.dpi(4f)
                marginEnd = ctx.dpi(10f)
            })
            if (e === justAdded) {
                row.alpha = 0f
                row.translationY = -ctx.dpi(10f).toFloat()
                row.animate().alpha(1f).translationY(0f).setDuration(240).setInterpolator(DecelerateInterpolator()).start()
            }
        }
        val add = TextView(ctx).apply {
            text = "Add effect"
            textSize = 13f
            setTextColor(C.TEXT)
            gravity = Gravity.CENTER
            background = roundBg(FX_GREY, 4f, ctx)
            contentDescription = "Add effect"
            setOnClickListener { v -> showAddMenu(v, list, owner) }
            pressAnim()
        }
        col.addView(add, LayoutParams(MATCH, ctx.dpi(26f)).apply {
            topMargin = ctx.dpi(12f)
            marginStart = ctx.dpi(10f)
            marginEnd = ctx.dpi(10f)
        })
        if (hint && list.isEmpty()) {
            col.addView(TextView(ctx).apply {
                text = "Live effects are non-destructive and can be changed at any time."
                textSize = 13f
                setTextColor(C.TEXT)
                setLineSpacing(0f, 1.15f)
                setPadding(ctx.dpi(12f), ctx.dpi(16f), ctx.dpi(12f), 0)
            })
        }
    }

    /** False when Manage plugins has this live effect switched off. */
    private fun rtOn(label: String): Boolean {
        val off = ctx.getSharedPreferences("ui", Context.MODE_PRIVATE).getStringSet("fxoff", emptySet()) ?: emptySet()
        return (label + " (live)") !in off
    }

    private fun showAddMenu(anchor: View, list: MutableList<RtEffect>, owner: String) {
        val flat = ctx.getSharedPreferences("prefs", Context.MODE_PRIVATE).getInt("effectMenuFlat", 0) == 1
        val items = buildMenu {
            if (flat) {
                for ((type, label) in RtFx.STANDARD) item(label, rtOn(label)) { addEffect(list, type, owner) }
            } else {
                sub("Effects") {
                    for ((type, label) in RtFx.STANDARD) item(label, rtOn(label)) { addEffect(list, type, owner) }
                }
            }
        }
        menus.show(anchor, items, list === project.masterFx)
    }

    private fun addEffect(list: MutableList<RtEffect>, type: String, owner: String) {
        val e = RtFx.create(type) ?: return
        hooks.begin()
        list.add(e)
        justAdded = e
        hooks.changed()
        rebuild()
        onOpenEditor?.invoke(e, RtFx.name(type) + " - " + owner)
    }

    private fun effectRow(e: RtEffect, list: MutableList<RtEffect>, owner: String, index: Int): View {
        val row = LinearLayout(ctx).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val grip = ImageView(ctx).apply {
            setImageResource(R.drawable.ic_grip)
            setColorFilter(C.DIM)
            setPadding(ctx.dpi(2f), ctx.dpi(6f), ctx.dpi(2f), ctx.dpi(6f))
        }
        row.addView(grip, LayoutParams(ctx.dpi(18f), MATCH))
        row.addView(powerButton(e.enabled, 28f) {
            hooks.begin()
            e.enabled = !e.enabled
            hooks.changed()
            rebuild()
        }, LayoutParams(ctx.dpi(28f), ctx.dpi(28f)).apply { marginStart = ctx.dpi(2f) })
        val nameBox = LinearLayout(ctx).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = roundBg(C.BG, 4f, ctx, C.LINE)
        }
        nameBox.addView(TextView(ctx).apply {
            text = RtFx.name(e.type)
            textSize = 12f
            setTextColor(if (e.enabled) C.TEXT else C.DIM)
            setSingleLine()
            gravity = Gravity.CENTER
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(ctx.dpi(8f), 0, ctx.dpi(4f), 0)
            setOnClickListener { onOpenEditor?.invoke(e, RtFx.name(e.type) + " - " + owner) }
        }, LayoutParams(0, MATCH, 1f))
        val arrow = TextView(ctx).apply {
            text = "▾"
            textSize = 11f
            setTextColor(C.TEXT)
            gravity = Gravity.CENTER
            setOnClickListener { v -> showRowMenu(v, e, list, owner) }
        }
        nameBox.addView(arrow, LayoutParams(ctx.dpi(28f), MATCH))
        row.addView(nameBox, LayoutParams(0, ctx.dpi(28f), 1f).apply { marginStart = ctx.dpi(6f) })
        attachDrag(grip, row, e, list)
        return row
    }

    /** The arrow on an effect row: Remove effect, then the effects to swap this one for. */
    private fun showRowMenu(anchor: View, e: RtEffect, list: MutableList<RtEffect>, owner: String) {
        val items = buildMenu {
            item("Remove effect") {
                hooks.begin()
                list.remove(e)
                hooks.changed()
                rebuild()
            }
            sub("Effects", checked = true) {
                for ((type, label) in RtFx.STANDARD) item(label, rtOn(label), checked = type == e.type) { swapEffect(list, e, type, owner) }
            }
        }
        menus.show(anchor, items)
    }

    private fun swapEffect(list: MutableList<RtEffect>, old: RtEffect, type: String, owner: String) {
        if (old.type == type) return
        val i = list.indexOf(old)
        if (i < 0) return
        val e = RtFx.create(type) ?: return
        e.enabled = old.enabled
        hooks.begin()
        list[i] = e
        hooks.changed()
        rebuild()
    }

    private fun move(list: MutableList<RtEffect>, from: Int, to: Int) {
        if (from < 0 || to < 0 || to >= list.size || from == to) return
        hooks.begin()
        val e = list.removeAt(from)
        list.add(to, e)
        hooks.changed()
        rebuild()
    }

    /** Dragging the grip slides the row, and dropping it reorders the chain. */
    private fun attachDrag(grip: View, row: View, e: RtEffect, list: MutableList<RtEffect>) {
        var startY = 0f
        var from = 0
        var step = 1f
        grip.setOnTouchListener { v, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    v.parent?.requestDisallowInterceptTouchEvent(true)
                    startY = ev.rawY
                    from = list.indexOf(e)
                    step = (row.height + ctx.dpi(8f)).toFloat()
                    row.elevation = ctx.dpi(6f).toFloat()
                    row.animate().alpha(0.85f).setDuration(100).start()
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val lo = -from * step
                    val hi = (list.size - 1 - from) * step
                    row.translationY = (ev.rawY - startY).coerceIn(lo, hi)
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    val shift = Math.round(row.translationY / step)
                    val to = (from + shift).coerceIn(0, max(0, list.size - 1))
                    if (ev.actionMasked == MotionEvent.ACTION_UP && to != from) {
                        move(list, from, to)
                    } else {
                        row.animate().translationY(0f).alpha(1f).setDuration(160).setInterpolator(DecelerateInterpolator()).start()
                        row.elevation = 0f
                    }
                    true
                }
                else -> false
            }
        }
    }
}


/** User presets for the effect windows: one list per effect type, kept in SharedPreferences. */
object FxPresets {
    private fun sp(ctx: Context) = ctx.getSharedPreferences("fxpresets", Context.MODE_PRIVATE)

    fun list(ctx: Context, type: String): List<Pair<String, FloatArray>> {
        val raw = sp(ctx).getString(type, null) ?: return emptyList()
        return try {
            val o = org.json.JSONObject(raw)
            o.keys().asSequence().sorted().map { k ->
                val a = o.getJSONArray(k)
                k to FloatArray(a.length()) { a.getDouble(it).toFloat() }
            }.toList()
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun save(ctx: Context, type: String, name: String, values: FloatArray) {
        val o = org.json.JSONObject(sp(ctx).getString(type, null) ?: "{}")
        o.put(name, org.json.JSONArray(values.map { it.toDouble() }))
        sp(ctx).edit().putString(type, o.toString()).apply()
    }

    fun delete(ctx: Context, type: String, name: String) {
        val o = org.json.JSONObject(sp(ctx).getString(type, null) ?: "{}")
        o.remove(name)
        sp(ctx).edit().putString(type, o.toString()).apply()
    }
}
