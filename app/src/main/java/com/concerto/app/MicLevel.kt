package com.concerto.app

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.TextView
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min

/**
 * The bar in the microphone level popup. It shows the live microphone level on a 0 to -60 dB scale
 * and carries a round slider handle that sets the input level (0 to 1, drawn left to right).
 */
class MicLevelView(ctx: Context) : View(ctx) {
    private val d = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private var shown = DB_MIN
    private var shader: LinearGradient? = null
    private var shaderW = 0f

    /** Input level from 0 to 1. */
    var gain = 1f
        set(v) { field = v.coerceIn(0f, 1f); invalidate() }

    var onGain: ((Float) -> Unit)? = null
    var onGainDone: (() -> Unit)? = null

    /** Feeds the latest peak (0 to 1). The bar rises at once and falls back at about 60 dB a second. */
    fun setLevel(peak: Float) {
        val db = if (peak <= 0.000001f) DB_MIN else (20f * log10(peak)).coerceIn(DB_MIN, 0f)
        shown = max(db, shown - 1f)
        invalidate()
    }

    fun clearLevel() {
        shown = DB_MIN
        invalidate()
    }

    private val padX get() = 12f * d
    private val barTop get() = 11f * d
    private val barH get() = 14f * d
    private val knobR get() = 8f * d

    override fun onMeasure(w: Int, h: Int) {
        setMeasuredDimension(MeasureSpec.getSize(w), (50f * d).toInt())
    }

    private fun dbX(db: Float, l: Float, r: Float) = l + (db - DB_MIN) / (0f - DB_MIN) * (r - l)

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val l = padX
        val r = w - padX
        // frame
        paint.style = Paint.Style.FILL
        paint.color = C.BG
        rect.set(0.5f * d, 0.5f * d, w - 0.5f * d, height - 0.5f * d)
        c.drawRoundRect(rect, 6f * d, 6f * d, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = d
        paint.color = C.LINE
        c.drawRoundRect(rect, 6f * d, 6f * d, paint)

        // bar track
        paint.style = Paint.Style.FILL
        paint.color = if (C.light) 0xFFD9DCE4.toInt() else C.LANE
        rect.set(l, barTop, r, barTop + barH)
        c.drawRoundRect(rect, 3f * d, 3f * d, paint)

        // level, in the same green to amber to red as the master meter
        if (shown > DB_MIN) {
            if (shader == null || shaderW != r - l) {
                shaderW = r - l
                shader = LinearGradient(
                    l, 0f, r, 0f,
                    intArrayOf(0xFF2EAA4A.toInt(), 0xFF2EAA4A.toInt(), 0xFFE0B030.toInt(), 0xFFEF5350.toInt()),
                    floatArrayOf(0f, 0.7f, 0.9f, 1f), Shader.TileMode.CLAMP
                )
            }
            paint.shader = shader
            rect.set(l, barTop, dbX(shown, l, r), barTop + barH)
            c.drawRoundRect(rect, 3f * d, 3f * d, paint)
            paint.shader = null
        }

        // scale
        paint.style = Paint.Style.FILL
        paint.color = C.DIM
        paint.textSize = 10f * d
        paint.textAlign = Paint.Align.CENTER
        val y = barTop + barH + 14f * d
        var db = -60
        while (db <= 0) {
            val x = dbX(db.toFloat(), l, r)
            val label = if (db == 0) "0" else "−" + (-db)
            // the end labels are pulled in so they do not run off the frame
            val tw = paint.measureText(label)
            c.drawText(label, min(max(x, tw / 2f + 3f * d), w - tw / 2f - 3f * d), y, paint)
            db += 6
        }

        // slider handle
        val kx = l + gain * (r - l)
        val ky = barTop + barH / 2f
        paint.style = Paint.Style.FILL
        paint.color = C.BG
        c.drawCircle(kx, ky, knobR, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1.5f * d
        paint.color = C.TEXT
        c.drawCircle(kx, ky, knobR - 0.75f * d, paint)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                val l = padX
                val r = width - padX
                gain = ((e.x - l) / (r - l)).coerceIn(0f, 1f)
                onGain?.invoke(gain)
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                onGainDone?.invoke()
                return true
            }
        }
        return super.onTouchEvent(e)
    }

    private companion object {
        const val DB_MIN = -60f
    }
}

/**
 * The popup under the toolbar's microphone button: input level, a note, and the two recording
 * options that are also in Edit, Preferences (so they stay in step).
 */
class MicLevelPopup(
    private val ctx: Context,
    private val prefs: Prefs,
    /** Level to show right now (0 to 1), or null when there is nothing to read. */
    private val peak: () -> Float?,
    private val onGain: (Float) -> Unit,
    private val onMonitor: (Boolean) -> Unit,
    private val onMetering: (Boolean) -> Unit,
    private val onDismissed: () -> Unit
) {
    private val d = ctx.resources.displayMetrics.density
    private var pop: PopupWindow? = null
    private var meter: MicLevelView? = null

    private fun dp(v: Int) = (v * d).toInt()

    val showing: Boolean get() = pop?.isShowing == true

    fun dismiss() {
        pop?.dismiss()
    }

    private fun check(text: String, on: Boolean, change: (Boolean) -> Unit) = CheckBox(ctx).apply {
        this.text = text
        textSize = 13f
        setTextColor(C.TEXT)
        buttonTintList = ColorStateList.valueOf(C.ACC)
        isChecked = on
        setPadding(dp(6), 0, 0, 0)
        minHeight = dp(34)
        setOnCheckedChangeListener { _, v -> change(v) }
    }

    fun show(anchor: View) {
        dismiss()
        val col = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(8))
        }
        col.addView(TextView(ctx).apply {
            text = "Microphone level"
            textSize = 13f
            setTextColor(C.TEXT)
        })
        val m = MicLevelView(ctx).apply {
            gain = prefs.micGain / 100f
            contentDescription = "Microphone level"
            onGain = { g -> this@MicLevelPopup.onGain(g) }
            onGainDone = { prefs.micGain = Math.round(gain * 100f) }
        }
        meter = m
        col.addView(m, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(8)
        })
        col.addView(TextView(ctx).apply {
            text = "Note: this sets Concerto’s microphone input level, not the system mic volume."
            textSize = 12f
            setTextColor(C.DIM)
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(8)
        })
        col.addView(View(ctx).apply { setBackgroundColor(C.LINE) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1).apply { setMargins(0, dp(8), 0, dp(4)) })
        col.addView(check("Turn on input monitoring (hear yourself while recording)", prefs.inputMonitor) {
            prefs.inputMonitor = it
            onMonitor(it)
        })
        col.addView(check("Show mic metering when not recording", prefs.micMeter) {
            prefs.micMeter = it
            if (!it) m.clearLevel()
            onMetering(it)
        })

        val w = min(dp(390), ctx.resources.displayMetrics.widthPixels - dp(16))
        val p = PopupWindow(col, w, ViewGroup.LayoutParams.WRAP_CONTENT)
        p.setBackgroundDrawable(GradientDrawable().apply {
            setColor(C.PANEL)
            setStroke(dp(1), C.LINE)
            cornerRadius = dp(6).toFloat()
        })
        p.elevation = dp(8).toFloat()
        p.animationStyle = R.style.PopAnim
        p.isOutsideTouchable = true
        p.isFocusable = true
        p.setOnDismissListener {
            if (pop === p) {
                pop = null
                meter = null
                onDismissed()
            }
        }
        pop = p

        val tick = object : Runnable {
            override fun run() {
                if (pop !== p) return
                m.setLevel(peak() ?: 0f)
                m.postOnAnimation(this)
            }
        }
        p.showAsDropDown(anchor, (anchor.width - w) / 2, dp(6))
        m.postOnAnimation(tick)
    }
}
