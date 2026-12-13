package com.concerto.app

import android.animation.ValueAnimator
import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.max
import kotlin.math.min

/** One stop of the tour. [target] gives the part of the screen to light up, or null to show the card in the middle. */
class TourStep(val title: String, val body: String, val target: () -> Rect?)

/**
 * The first-use tour: the screen goes dim, a bright window moves from one control to the next and a small card
 * says what each one does. Next and Back move between stops, Skip or the Back key leaves. The window glides
 * between controls and gently pulses, and the card slides in again for every stop.
 */
class Tour(private val act: Activity, private val steps: List<TourStep>, private val onEnd: (finished: Boolean) -> Unit) {
    private val d = act.resources.displayMetrics.density
    private fun dp(v: Int) = (v * d).toInt()
    private var index = 0
    private lateinit var overlay: Overlay
    private lateinit var card: LinearLayout
    private lateinit var titleView: TextView
    private lateinit var bodyView: TextView
    private lateinit var dotsView: DotsView
    private lateinit var skip: TextView
    private lateinit var back: TextView
    private lateinit var next: TextView
    private var ended = false

    fun start() {
        val host = act.window.decorView as ViewGroup
        overlay = Overlay(act)
        card = buildCard()
        overlay.addView(card, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        host.addView(overlay, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        overlay.alpha = 0f
        overlay.animate().alpha(1f).setDuration(260).start()
        overlay.requestFocus()
        show(0, 0)
    }

    private fun buildCard(): LinearLayout {
        titleView = TextView(act).apply {
            textSize = 17f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(C.TEXT)
        }
        bodyView = TextView(act).apply {
            textSize = 14f
            setTextColor(C.TEXT)
            alpha = 0.85f
            setPadding(0, dp(6), 0, dp(14))
            setLineSpacing(dp(2).toFloat(), 1f)
        }
        dotsView = DotsView(act)
        fun chip(label: String, filled: Boolean, onTap: () -> Unit) = TextView(act).apply {
            text = label
            textSize = 14f
            gravity = Gravity.CENTER
            setTypeface(typeface, if (filled) Typeface.BOLD else Typeface.NORMAL)
            setTextColor(if (filled) Color.WHITE else C.TEXT)
            background = GradientDrawable().apply {
                cornerRadius = dp(6).toFloat()
                setColor(if (filled) C.ACC else Color.TRANSPARENT)
            }
            setPadding(dp(14), dp(8), dp(14), dp(8))
            setOnClickListener { onTap() }
            setOnTouchListener { v, e ->
                when (e.action) {
                    MotionEvent.ACTION_DOWN -> v.animate().scaleX(0.94f).scaleY(0.94f).setDuration(80).start()
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> v.animate().scaleX(1f).scaleY(1f).setDuration(160).start()
                }
                false
            }
        }
        skip = chip("Skip tour", false) { end(false) }
        back = chip("Back", false) { go(-1) }
        next = chip("Next", true) { go(1) }
        val buttons = LinearLayout(act).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(skip, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(View(act), LinearLayout.LayoutParams(0, 1, 1f))
            addView(back, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(6) })
            addView(next, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        return LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(16), dp(18), dp(12))
            background = GradientDrawable().apply {
                cornerRadius = dp(12).toFloat()
                setColor(C.PANEL)
                setStroke(dp(1), C.LINE)
            }
            elevation = dp(12).toFloat()
            addView(titleView)
            addView(bodyView)
            addView(dotsView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(10)).apply { bottomMargin = dp(12) })
            addView(buttons)
        }
    }

    private fun go(delta: Int) {
        val n = index + delta
        if (n < 0) return
        if (n >= steps.size) { end(true); return }
        show(n, delta)
    }

    private fun show(i: Int, dir: Int) {
        index = i
        val s = steps[i]
        titleView.text = s.title
        bodyView.text = s.body
        dotsView.set(steps.size, i)
        back.visibility = if (i == 0) View.GONE else View.VISIBLE
        skip.visibility = if (i == steps.size - 1) View.GONE else View.VISIBLE
        next.text = if (i == steps.size - 1) "Done" else if (i == 0) "Start" else "Next"
        val r = s.target()?.let { raw ->
            val l = IntArray(2)
            overlay.getLocationOnScreen(l)
            Rect(raw).also { it.offset(-l[0], -l[1]) }
        }
        overlay.moveTo(r?.let { RectF(it) })
        // The card slides in again beside the lit control.
        card.alpha = 0f
        card.visibility = View.INVISIBLE
        overlay.post {
            overlay.placeCard(card, r)
            card.visibility = View.VISIBLE
            card.translationY = dp(14).toFloat() * (if (dir >= 0) 1 else -1)
            card.animate().alpha(1f).translationY(0f).setDuration(280).setInterpolator(DecelerateInterpolator(1.6f)).start()
        }
    }

    private fun end(finished: Boolean) {
        if (ended) return
        ended = true
        overlay.animate().alpha(0f).setDuration(220).withEndAction {
            (overlay.parent as? ViewGroup)?.removeView(overlay)
            onEnd(finished)
        }.start()
    }

    /** The dim layer with the bright window. It takes every touch so the app below cannot be used during the tour. */
    private inner class Overlay(ctx: Context) : FrameLayout(ctx) {
        private val dim = Paint().apply { color = 0xCC05070C.toInt() }
        private val clear = Paint(Paint.ANTI_ALIAS_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR) }
        private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = dp(2).toFloat() }
        private var from = RectF()
        private var to: RectF? = null
        private var cur: RectF? = null
        private var glide = 1f
        private var pulse = 0f
        private var glideAnim: ValueAnimator? = null
        private val pulseAnim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 1300
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener { pulse = it.animatedValue as Float; invalidate() }
        }

        init {
            setWillNotDraw(false)
            setLayerType(LAYER_TYPE_HARDWARE, null)
            isFocusableInTouchMode = true
            isClickable = true
        }

        override fun onAttachedToWindow() {
            super.onAttachedToWindow()
            pulseAnim.start()
        }

        override fun onDetachedFromWindow() {
            pulseAnim.cancel()
            glideAnim?.cancel()
            super.onDetachedFromWindow()
        }

        override fun dispatchKeyEvent(e: KeyEvent): Boolean {
            if (e.keyCode == KeyEvent.KEYCODE_BACK) {
                if (e.action == KeyEvent.ACTION_UP) { if (index > 0) go(-1) else end(false) }
                return true
            }
            return super.dispatchKeyEvent(e)
        }

        /** Glides the bright window to a new control. A null target closes it so only the card shows. */
        fun moveTo(r: RectF?) {
            val old = cur
            from = if (old != null) RectF(old) else if (r != null) RectF(r.centerX(), r.centerY(), r.centerX(), r.centerY()) else RectF()
            to = r?.let { RectF(it).also { x -> x.inset(-dp(6).toFloat(), -dp(6).toFloat()) } }
            glideAnim?.cancel()
            if (to == null) { cur = null; invalidate(); return }
            glide = 0f
            glideAnim = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 380
                interpolator = AccelerateDecelerateInterpolator()
                addUpdateListener {
                    glide = it.animatedValue as Float
                    val t = to ?: return@addUpdateListener
                    cur = RectF(
                        from.left + (t.left - from.left) * glide, from.top + (t.top - from.top) * glide,
                        from.right + (t.right - from.right) * glide, from.bottom + (t.bottom - from.bottom) * glide
                    )
                    invalidate()
                }
                start()
            }
        }

        /** Puts the card under the lit control when it is in the top half of the screen, above it otherwise. */
        fun placeCard(c: View, target: Rect?) {
            val w = min(width - dp(24), dp(340))
            c.layoutParams = (c.layoutParams as LayoutParams).also { it.width = w }
            c.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
            val h = c.measuredHeight
            val lp = c.layoutParams as LayoutParams
            lp.gravity = Gravity.TOP or Gravity.START
            if (target == null) {
                lp.leftMargin = (width - w) / 2
                lp.topMargin = (height - h) / 2
            } else {
                lp.leftMargin = (target.centerX() - w / 2).coerceIn(dp(12), max(dp(12), width - w - dp(12)))
                val gap = dp(18)
                lp.topMargin = if (target.centerY() < height / 2) min(target.bottom + gap, height - h - dp(12))
                else max(target.top - gap - h, dp(12))
            }
            c.layoutParams = lp
        }

        override fun onDraw(canvas: Canvas) {
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), dim)
            val r = cur ?: return
            val rad = min(dp(12).toFloat(), min(r.width(), r.height()) / 2f)
            canvas.drawRoundRect(r, rad, rad, clear)
            // A ring that grows outward and fades, over and over.
            val grow = dp(10) * pulse
            ring.color = C.ACC
            ring.alpha = ((1f - pulse) * 230).toInt()
            canvas.drawRoundRect(r.left - grow, r.top - grow, r.right + grow, r.bottom + grow, rad + grow, rad + grow, ring)
        }

        override fun onTouchEvent(e: MotionEvent): Boolean = true
    }

    /** Small progress dots; the current one is long and in the accent color. */
    private inner class DotsView(ctx: Context) : View(ctx) {
        private var n = 0
        private var at = 0
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)
        fun set(count: Int, current: Int) { n = count; at = current; requestLayout(); invalidate() }
        override fun onMeasure(w: Int, h: Int) {
            setMeasuredDimension(n * dp(14) + dp(12), dp(10))
        }
        override fun onDraw(c: Canvas) {
            val cy = height / 2f
            var x = dp(4).toFloat()
            for (i in 0 until n) {
                val on = i == at
                p.color = if (on) C.ACC else C.LINE
                val wid = if (on) dp(14).toFloat() else dp(6).toFloat()
                c.drawRoundRect(x, cy - dp(3), x + wid, cy + dp(3), dp(3).toFloat(), dp(3).toFloat(), p)
                x += wid + dp(5)
            }
        }
    }

    companion object {
        /** The on-screen rectangle of a view, or null while it is not on screen. */
        fun rectOf(v: View?): Rect? {
            if (v == null || !v.isShown || v.width == 0) return null
            val loc = IntArray(2)
            v.getLocationOnScreen(loc)
            return Rect(loc[0], loc[1], loc[0] + v.width, loc[1] + v.height)
        }

        fun union(a: Rect?, b: Rect?): Rect? = when {
            a == null -> b
            b == null -> a
            else -> Rect(a).also { it.union(b) }
        }
    }
}
