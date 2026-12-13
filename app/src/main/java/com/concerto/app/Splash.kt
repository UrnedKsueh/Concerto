package com.concerto.app

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.os.Build
import android.provider.Settings
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.animation.LinearInterpolator

/**
 * The animation shown when Concerto starts: the Concerto mark on the dark background, which settles into
 * place and then rises a little to make room for the name fading in underneath. There is no badge behind
 * the mark. It is drawn with Canvas, so it needs no library, and it allocates nothing while it runs.
 * It lasts about 1.3 seconds, a tap skips it, and it is left out when the system animations are switched off
 * or when the person turns it off in the View menu.
 */
class SplashView(ctx: Context) : View(ctx) {
    private val dp = ctx.resources.displayMetrics.density
    private val bg = 0xFF14171F.toInt()
    private val word = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFE8ECF4.toInt()
        textAlign = Paint.Align.CENTER
        textSize = 20f * dp
        letterSpacing = 0.35f
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    // The mark is navy in the drawable, which would vanish on the dark background, so it is tinted light blue.
    private val mark = ctx.getDrawable(R.drawable.ic_mark)!!.mutate().apply { setTint(0xFFAEC6FF.toInt()) }
    private val half = (108f * 1.9f / 2f * dp).toInt()
    private var t = 0f
    private var anim: ValueAnimator? = null
    private var done = false

    private fun ease(x: Float): Float {
        val u = x.coerceIn(0f, 1f)
        return 1f - (1f - u) * (1f - u) * (1f - u)
    }

    private fun overshoot(x: Float): Float {
        val u = x.coerceIn(0f, 1f) - 1f
        return u * u * (3f * u + 2f) + 1f
    }

    fun start() {
        // The whole view fades out at the end, so draw it once into a hardware layer instead of every frame.
        setLayerType(LAYER_TYPE_HARDWARE, null)
        val a = ValueAnimator.ofFloat(0f, 1f)
        a.duration = TOTAL_MS
        a.interpolator = LinearInterpolator()
        a.addUpdateListener {
            t = it.animatedValue as Float
            // The last part fades the whole screen out to reveal the app.
            this.alpha = 1f - ease((t - 0.74f) / 0.26f)
            invalidate()
        }
        a.addListener(object : AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: Animator) { finish() }
        })
        anim = a
        a.start()
    }

    private fun finish() {
        if (done) return
        done = true
        anim?.cancel()
        (parent as? ViewGroup)?.removeView(this)
        released()
    }

    /** A tap fades the animation out quickly. */
    private fun skip() {
        if (done) return
        anim?.removeAllListeners()
        anim?.cancel()
        animate().alpha(0f).setDuration(150).withEndAction { finish() }.start()
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_DOWN) skip()
        return true
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        done = true
        anim?.removeAllListeners()
        anim?.cancel()
        released()
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(bg)
        val cx = width / 2f
        val cy = height / 2f

        // Android 12 and newer already show the mark at full size, so carry on from there with no jump.
        // Older versions have no system start screen like that, so the mark fades and pops in instead.
        val intro = overshoot(t / 0.3f)
        val scale = if (Build.VERSION.SDK_INT >= 31) 1f else 0.7f + 0.3f * intro
        val markAlpha = if (Build.VERSION.SDK_INT >= 31) 1f else ease(t / 0.2f)

        // Once settled, the mark rises a little to make room for the name.
        val lift = ease((t - 0.2f) / 0.35f) * 18f * dp

        canvas.save()
        canvas.translate(cx, cy - lift)
        canvas.scale(scale, scale)
        mark.alpha = (markAlpha * 255f).toInt()
        mark.setBounds(-half, -half, half, half)
        mark.draw(canvas)
        canvas.restore()

        // The name rises into place under the mark.
        val w = ease((t - 0.3f) / 0.3f)
        word.alpha = (w * 255f).toInt()
        canvas.drawText("CONCERTO", cx, cy + 70f * dp + (1f - w) * 12f * dp, word)
    }

    companion object {
        private const val TOTAL_MS = 1300L

        private var running = false
        private val waiting = ArrayList<() -> Unit>()

        /** Runs the block now, or as soon as the start animation is gone, so a prompt never covers the logo. Main thread only. */
        fun whenDone(block: () -> Unit) {
            if (running) waiting.add(block) else block()
        }

        private fun released() {
            running = false
            val list = ArrayList(waiting)
            waiting.clear()
            for (b in list) {
                try { b() } catch (e: Throwable) { }
            }
        }

        /** Puts the animation on top of the screen. Does nothing when the system animations are off. */
        fun show(act: Activity) {
            val scale = try {
                Settings.Global.getFloat(act.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
            } catch (e: Exception) {
                1f
            }
            if (scale == 0f) return
            val v = SplashView(act)
            running = true
            try {
                act.addContentView(v, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                v.start()
            } catch (e: Throwable) {
                released()
            }
        }
    }
}
