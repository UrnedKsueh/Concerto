package com.concerto.app

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.drawable.Drawable
import android.view.MotionEvent
import android.view.View
import android.view.ViewOutlineProvider
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import kotlin.math.min
import kotlin.math.sin

/**
 * Short tap animation shared by every icon button: shrinks (and optionally dims) on press, then
 * springs back with a small overshoot. The touch listener does not consume the event, so clicks
 * and long presses behave exactly as before.
 */
fun View.pressAnim(dim: Boolean = true) {
    setOnTouchListener { v, e ->
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> v.animate().scaleX(0.86f).scaleY(0.86f).alpha(if (dim) 0.85f else 1f)
                .setDuration(80).setInterpolator(DecelerateInterpolator()).start()
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                v.animate().scaleX(1f).scaleY(1f).alpha(1f)
                    .setDuration(240).setInterpolator(OvershootInterpolator(3f)).start()
                // A bare line icon (no box behind it) also gives a small wiggle on a tap.
                if (e.actionMasked == MotionEvent.ACTION_UP && v is android.widget.ImageView && v.background == null) {
                    android.animation.ObjectAnimator.ofFloat(v, View.ROTATION, 0f, -16f, 12f, -7f, 3f, 0f)
                        .setDuration(380).start()
                }
            }
        }
        false
    }
}

/** Rounded button background shared by the transport and toolbar buttons. */
abstract class BaseBtn(ctx: Context, private val radiusDp: Float) : View(ctx) {
    protected val p = Paint(Paint.ANTI_ALIAS_FLAG)
    protected val dens = resources.displayMetrics.density

    // The pressed colour is already drawn in the background, so only the scale animates here.
    init { pressAnim(dim = false) }

    var active = false
        set(v) { field = v; activeChanged(); invalidate() }

    protected open fun activeChanged() {}

    protected open fun bgColor(): Int = if (active) C.ACC else C.BG

    override fun dispatchSetPressed(pressed: Boolean) {
        super.dispatchSetPressed(pressed)
        invalidate()
    }

    protected fun drawBg(c: Canvas): Int {
        val w = width.toFloat()
        val h = height.toFloat()
        val r = radiusDp * dens
        val bg = bgColor()
        val shown = if (isPressed) {
            if (bg == C.BG) C.LINE else (bg and 0x00FFFFFF) or 0xCC000000.toInt()
        } else bg
        p.style = Paint.Style.FILL
        p.color = shown
        c.drawRoundRect(0f, 0f, w, h, r, r, p)
        if (bg == C.BG) {
            p.style = Paint.Style.STROKE
            p.strokeWidth = dens
            p.color = C.LINE
            c.drawRoundRect(0.5f, 0.5f, w - 0.5f, h - 0.5f, r, r, p)
            p.style = Paint.Style.FILL
        }
        return bg
    }
}

/**
 * Play, pause, stop and record, drawn as solid shapes. Play and pause swap with a small spring, and
 * the record button pulses while it is recording. flat drops the box (for the phone's bottom bar),
 * and ringColor draws a ring of that colour round a round button, like a cut-out in the bar behind it.
 */
class IconButton(
    ctx: Context, kind0: Kind, private val primary: Boolean = false, radiusDp: Float = 12f,
    private val flat: Boolean = false, private val ringColor: Int = 0
) : BaseBtn(ctx, radiusDp) {
    enum class Kind { PLAY, PAUSE, STOP, REC }

    private var prevKind: Kind = kind0
    private var swap = 1f
    private var swapAnim: ValueAnimator? = null
    private var pulse = 0f
    private var pulseAnim: ValueAnimator? = null

    var kind: Kind = kind0
        set(v) {
            if (v == field) return
            prevKind = field
            field = v
            swapAnim?.cancel()
            swap = 0f
            swapAnim = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 300
                interpolator = OvershootInterpolator(2.2f)
                addUpdateListener { swap = it.animatedValue as Float; invalidate() }
                start()
            }
            invalidate()
        }

    private val path = Path()

    init {
        if (ringColor != 0) {
            elevation = 8f * dens
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: android.graphics.Outline) {
                    outline.setOval(0, 0, view.width, view.height)
                }
            }
        }
    }

    override fun bgColor(): Int = when {
        primary -> C.ACC
        kind == Kind.REC && active -> C.REC
        else -> C.BG
    }

    override fun activeChanged() {
        if (kind == Kind.REC && active) {
            if (pulseAnim == null) {
                pulseAnim = ValueAnimator.ofFloat(0f, 1f).apply {
                    duration = 1100
                    repeatCount = ValueAnimator.INFINITE
                    interpolator = AccelerateDecelerateInterpolator()
                    addUpdateListener { pulse = it.animatedValue as Float; invalidate() }
                    start()
                }
            }
        } else {
            pulseAnim?.cancel()
            pulseAnim = null
            pulse = 0f
        }
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        pulseAnim?.cancel()
        pulseAnim = null
        swapAnim?.cancel()
    }

    private fun shape(c: Canvas, k: Kind, cx: Float, cy: Float, s: Float, color: Int, scale: Float, alpha: Float) {
        if (alpha <= 0.01f || scale <= 0.01f) return
        p.style = Paint.Style.FILL
        p.color = color
        p.alpha = (alpha * 255f).toInt().coerceIn(0, 255)
        c.save()
        c.scale(scale, scale, cx, cy)
        when (k) {
            Kind.PLAY -> {
                path.reset()
                path.moveTo(cx - s * 0.7f, cy - s)
                path.lineTo(cx - s * 0.7f, cy + s)
                path.lineTo(cx + s, cy)
                path.close()
                c.drawPath(path, p)
            }
            Kind.PAUSE -> {
                c.drawRect(cx - s * 0.9f, cy - s, cx - s * 0.2f, cy + s, p)
                c.drawRect(cx + s * 0.2f, cy - s, cx + s * 0.9f, cy + s, p)
            }
            Kind.STOP -> c.drawRect(cx - s * 0.9f, cy - s * 0.9f, cx + s * 0.9f, cy + s * 0.9f, p)
            Kind.REC -> c.drawCircle(cx, cy, s, p)
        }
        c.restore()
        p.alpha = 255
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val cx = w / 2
        val cy = h / 2
        if (ringColor != 0) {
            p.style = Paint.Style.FILL
            p.color = ringColor
            c.drawCircle(cx, cy, min(w, h) / 2, p)
            val bg = bgColor()
            p.color = if (isPressed) (bg and 0x00FFFFFF) or 0xCC000000.toInt() else bg
            c.drawCircle(cx, cy, min(w, h) / 2 - 5f * dens, p)
        } else if (flat) {
            if (isPressed) {
                p.style = Paint.Style.FILL
                p.color = C.LINE
                c.drawCircle(cx, cy, min(w, h) / 2 - 2f * dens, p)
            }
        } else {
            drawBg(c)
        }
        val s = min(w, h) * (if (flat) 0.17f else 0.22f)
        val color = when {
            flat -> if (kind == Kind.REC) C.REC else C.TEXT
            kind == Kind.REC && !active -> C.REC
            else -> 0xFFFFFFFF.toInt()
        }
        if (kind == Kind.REC && active && flat) {
            // A ring that grows and fades, so a running recording is easy to see.
            p.style = Paint.Style.STROKE
            p.strokeWidth = 2f * dens
            p.color = C.REC
            p.alpha = ((1f - pulse) * 200f).toInt().coerceIn(0, 255)
            c.drawCircle(cx, cy, s + pulse * s * 1.6f, p)
            p.alpha = 255
            p.style = Paint.Style.FILL
        }
        val breathe = if (kind == Kind.REC && active) 1f + 0.12f * sin(pulse * 2f * Math.PI.toFloat()) else 1f
        if (swap < 1f && prevKind != kind) {
            shape(c, prevKind, cx, cy, s, color, (1f - swap).coerceAtLeast(0f), 1f - swap)
            shape(c, kind, cx, cy, s, color, swap, swap.coerceIn(0f, 1f))
        } else {
            shape(c, kind, cx, cy, s, color, breathe, 1f)
        }
    }
}

/** What a [NavButton] does with its icon when it is tapped. */
enum class NavAnim { NONE, SPIN_LEFT, SPIN_RIGHT, QUARTER }

/**
 * A flat line icon for the phone's bottom bar. It springs on press like the other buttons and plays
 * its own small animation on a tap: undo spins back, redo spins forward, add and menu turn a quarter.
 * A small dot under the icon shows when it is on.
 */
class NavButton(ctx: Context, res: Int, private val anim: NavAnim = NavAnim.NONE) : View(ctx) {
    private val dens = resources.displayMetrics.density
    private val icon: Drawable = ctx.getDrawable(res)!!.mutate()
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)

    var active = false
        set(v) { field = v; invalidate() }

    init {
        pressAnim()
        isClickable = true
    }

    /** Plays the tap animation. Called from the click handler, so it also runs for keyboard clicks. */
    fun bump() {
        animate().cancel()
        when (anim) {
            NavAnim.SPIN_LEFT -> spin(-360f)
            NavAnim.SPIN_RIGHT -> spin(360f)
            NavAnim.QUARTER -> spin(90f)
            NavAnim.NONE -> {}
        }
    }

    private fun spin(by: Float) {
        rotation = 0f
        animate().rotation(by).setDuration(380).setInterpolator(DecelerateInterpolator(1.6f))
            .withEndAction { rotation = 0f }.start()
    }

    override fun dispatchSetPressed(pressed: Boolean) {
        super.dispatchSetPressed(pressed)
        invalidate()
    }

    override fun onDraw(c: Canvas) {
        val cx = width / 2
        val cy = height / 2
        if (isPressed) {
            p.style = Paint.Style.FILL
            p.color = C.LINE
            c.drawCircle(cx.toFloat(), cy.toFloat(), minOf(width, height) / 2f - 2f * dens, p)
        }
        val half = (11f * dens).toInt()
        icon.setBounds(cx - half, cy - half, cx + half, cy + half)
        icon.setTint(if (active) C.ACC else C.TEXT)
        icon.draw(c)
        if (active) {
            p.style = Paint.Style.FILL
            p.color = C.ACC
            c.drawRoundRect(cx - 7f * dens, height - 6f * dens, cx + 7f * dens, height - 3.5f * dens, 2f * dens, 2f * dens, p)
        }
    }
}

/** What the icon inside a [VecButton] does when the button is tapped. */
private enum class IconFx { POP, PULSE, SPIN_L, SPIN_R, QUARTER, WIGGLE, SHAKE, HOP }

private fun fxFor(res: Int): IconFx = when (res) {
    R.drawable.ic_undo -> IconFx.SPIN_L
    R.drawable.ic_redo, R.drawable.ic_loop, R.drawable.ic_reset, R.drawable.ic_gear -> IconFx.SPIN_R
    R.drawable.ic_plus, R.drawable.ic_folder_plus, R.drawable.ic_x -> IconFx.QUARTER
    R.drawable.ic_cut, R.drawable.ic_trim, R.drawable.ic_fx, R.drawable.ic_silence, R.drawable.ic_copy, R.drawable.ic_paste -> IconFx.WIGGLE
    R.drawable.ic_trash -> IconFx.SHAKE
    R.drawable.ic_export, R.drawable.ic_save, R.drawable.ic_folder, R.drawable.ic_file, R.drawable.ic_chev_d, R.drawable.ic_chev_r -> IconFx.HOP
    R.drawable.ic_zi, R.drawable.ic_zo, R.drawable.ic_zfit, R.drawable.ic_zsel, R.drawable.ic_ztog,
    R.drawable.ic_mic, R.drawable.ic_speaker, R.drawable.ic_speaker_off, R.drawable.ic_spectral, R.drawable.ic_grid -> IconFx.PULSE
    else -> IconFx.POP
}

/**
 * Toolbar button showing one of the line icons from res/drawable. Only the icon moves on a tap (the
 * button box keeps its press spring): undo and redo spin, add turns a quarter, cut and effects wiggle,
 * delete shakes, save and import hop, zoom and level icons pulse, and the rest pop.
 */
class VecButton(ctx: Context, private var res: Int, radiusDp: Float) : BaseBtn(ctx, radiusDp) {
    private var icon: Drawable = ctx.getDrawable(res)!!.mutate()
    private var fx = fxFor(res)
    private var t = 1f
    private var tapAnim: ValueAnimator? = null

    fun setIcon(res: Int) {
        this.res = res
        fx = fxFor(res)
        icon = context.getDrawable(res)!!.mutate()
        invalidate()
    }

    override fun performClick(): Boolean {
        playIcon()
        return super.performClick()
    }

    private fun playIcon() {
        tapAnim?.cancel()
        t = 0f
        tapAnim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 420
            interpolator = DecelerateInterpolator(1.3f)
            addUpdateListener { t = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        tapAnim?.cancel()
        t = 1f
    }

    override fun onDraw(c: Canvas) {
        drawBg(c)
        val half = (9f * dens).toInt()
        val cx = width / 2
        val cy = height / 2
        icon.setBounds(cx - half, cy - half, cx + half, cy + half)
        icon.setTint(if (active) 0xFFFFFFFF.toInt() else C.TEXT)
        c.save()
        if (t < 1f) {
            val pi = Math.PI.toFloat()
            when (fx) {
                IconFx.SPIN_L -> c.rotate(-360f * t, cx.toFloat(), cy.toFloat())
                IconFx.SPIN_R -> c.rotate(360f * t, cx.toFloat(), cy.toFloat())
                IconFx.QUARTER -> c.rotate(90f * t, cx.toFloat(), cy.toFloat())
                IconFx.WIGGLE -> c.rotate(sin(t * 4f * pi) * (1f - t) * 20f, cx.toFloat(), cy.toFloat())
                IconFx.SHAKE -> c.translate(sin(t * 6f * pi) * (1f - t) * 3f * dens, 0f)
                IconFx.HOP -> c.translate(0f, -sin(t * pi) * 4f * dens)
                IconFx.PULSE -> {
                    val k = 1f + 0.3f * sin(t * pi)
                    c.scale(k, k, cx.toFloat(), cy.toFloat())
                }
                IconFx.POP -> {
                    val k = 1f + 0.22f * sin(t * pi)
                    c.scale(k, k, cx.toFloat(), cy.toFloat())
                }
            }
        }
        icon.draw(c)
        c.restore()
    }
}
