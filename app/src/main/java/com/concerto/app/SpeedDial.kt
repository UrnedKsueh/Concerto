package com.concerto.app

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/**
 * One row of the phone menu. children opens a second list in place (return null to stay closed, for
 * example when a toast already explained why). on lights the row, back draws the arrow turned round.
 */
class DialItem(
    val label: String,
    val icon: Int,
    val on: Boolean = false,
    val enabled: Boolean = true,
    val back: Boolean = false,
    val children: (() -> List<DialItem>?)? = null,
    val action: (() -> Unit)? = null
)

/**
 * The phone menu, laid out as a rising stack: the screen dims, rounded rows with an icon
 * and a label rise one after another from the corner, and a round close button sits where the menu
 * button was. Rows that have children swap the list in place, with a Back row nearest the thumb.
 */
class SpeedDial(private val ctx: Context, private val host: FrameLayout, private val anchor: View) {
    private val d = ctx.resources.displayMetrics.density
    private fun dp(v: Int) = (v * d).toInt()

    private var overlay: FrameLayout? = null
    private var scrim: View? = null
    private var column: LinearLayout? = null
    private var fab: FrameLayout? = null
    private var closing = false
    private val stack = ArrayList<List<DialItem>>()
    private var current: List<DialItem> = emptyList()

    val isOpen: Boolean get() = overlay != null && !closing

    // Dark tint of the accent for the rows, a light tint for the close button.
    private val rowFill = mix(C.ACC, 0xFF000000.toInt(), 0.5f)
    private val rowOn = C.ACC
    private val fabFill = mix(C.ACC, 0xFFFFFFFF.toInt(), 0.65f)
    private val fabInk = mix(C.ACC, 0xFF000000.toInt(), 0.65f)

    private fun mix(a: Int, b: Int, t: Float): Int {
        val r = (Color.red(a) * (1 - t) + Color.red(b) * t).toInt()
        val g = (Color.green(a) * (1 - t) + Color.green(b) * t).toInt()
        val bl = (Color.blue(a) * (1 - t) + Color.blue(b) * t).toInt()
        return Color.rgb(r, g, bl)
    }

    fun show(items: List<DialItem>) {
        if (overlay != null) return
        val a = IntArray(2)
        val h = IntArray(2)
        anchor.getLocationInWindow(a)
        host.getLocationInWindow(h)
        val cx = a[0] - h[0] + anchor.width / 2
        val cy = a[1] - h[1] + anchor.height / 2
        val fabSize = dp(56)

        val ov = FrameLayout(ctx)
        val sc = View(ctx).apply {
            setBackgroundColor(0xCC090B11.toInt())
            alpha = 0f
            setOnClickListener { back() }
        }
        ov.addView(sc, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        val rightEdge = (cx + fabSize / 2).coerceAtMost(host.width - dp(12))
        val col = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.END
        }
        val colLp = FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.END)
        colLp.rightMargin = host.width - rightEdge
        colLp.bottomMargin = host.height - (cy - fabSize / 2) + dp(14)
        ov.addView(col, colLp)

        val f = FrameLayout(ctx).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(fabFill)
            }
            elevation = dp(6).toFloat()
            setOnClickListener { close(true) }
            addView(ImageView(ctx).apply {
                setImageResource(R.drawable.ic_x)
                setColorFilter(fabInk)
            }, FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER))
        }
        val fLp = FrameLayout.LayoutParams(fabSize, fabSize, Gravity.TOP or Gravity.START)
        fLp.leftMargin = cx - fabSize / 2
        fLp.topMargin = cy - fabSize / 2
        ov.addView(f, fLp)

        overlay = ov
        scrim = sc
        column = col
        fab = f
        host.addView(ov, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        sc.animate().alpha(1f).setDuration(180).start()
        f.rotation = -90f
        f.scaleX = 0.6f
        f.scaleY = 0.6f
        f.animate().rotation(0f).scaleX(1f).scaleY(1f).setDuration(260)
            .setInterpolator(OvershootInterpolator(1.6f)).start()

        stack.clear()
        current = items
        fill(items, true)
    }

    /** Puts rows into the column, last row nearest the close button, and floats them in from the bottom up. */
    private fun fill(items: List<DialItem>, first: Boolean) {
        val col = column ?: return
        col.removeAllViews()
        val shown = if (stack.isEmpty()) items else items + DialItem("Back", R.drawable.ic_chev_r, back = true)
        for ((i, it) in shown.withIndex()) {
            val row = row(it)
            col.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(48)).apply {
                topMargin = if (i == 0) 0 else dp(10)
                gravity = Gravity.END
            })
            val fromBottom = shown.size - 1 - i
            (row.tag as? View)?.let { ic ->
                // The icon pops in just after its row arrives.
                ic.scaleX = 0f
                ic.scaleY = 0f
                ic.animate().scaleX(1f).scaleY(1f).setStartDelay((if (first) 60 else 0) + fromBottom * 30L + 140L)
                    .setDuration(260).setInterpolator(OvershootInterpolator(2.6f)).start()
            }
            row.alpha = 0f
            row.translationY = dp(28).toFloat()
            row.scaleX = 0.85f
            row.scaleY = 0.85f
            row.post {
                row.pivotX = row.width.toFloat()
                row.pivotY = row.height.toFloat()
                row.animate().alpha(1f).translationY(0f).scaleX(1f).scaleY(1f)
                    .setStartDelay((if (first) 60 else 0) + fromBottom * 30L).setDuration(240)
                    .setInterpolator(OvershootInterpolator(1.1f))
                    .withEndAction { row.animate().setStartDelay(0) }.start()
            }
        }
    }

    private fun row(m: DialItem): View {
        val ink = 0xFFFFFFFF.toInt()
        val r = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(18), 0, dp(if (m.children != null) 14 else 22), 0)
            background = GradientDrawable().apply {
                cornerRadius = dp(24).toFloat()
                setColor(if (m.on) rowOn else rowFill)
            }
            elevation = dp(3).toFloat()
            alpha = if (m.enabled) 1f else 0.5f
        }
        val ic = ImageView(ctx).apply {
            setImageResource(m.icon)
            setColorFilter(ink)
            if (m.back) rotation = 180f
        }
        r.tag = ic
        r.addView(ic, LinearLayout.LayoutParams(dp(22), dp(22)))
        r.addView(TextView(ctx).apply {
            text = m.label
            textSize = 15f
            setTextColor(ink)
            typeface = Typeface.DEFAULT_BOLD
            setSingleLine()
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(12) })
        if (m.children != null) {
            r.addView(ImageView(ctx).apply {
                setImageResource(R.drawable.ic_chev_r)
                setColorFilter(0xAAFFFFFF.toInt())
            }, LinearLayout.LayoutParams(dp(18), dp(18)).apply { marginStart = dp(8) })
        }
        if (m.enabled) {
            r.pressAnim(dim = false)
            r.setOnClickListener {
                // The icon gives a small wiggle (or a spin for Back) as the row is chosen.
                if (!m.back) {
                    android.animation.ObjectAnimator.ofFloat(ic, View.ROTATION, 0f, -18f, 14f, -8f, 0f).setDuration(300).start()
                }
                val kids = m.children
                when {
                    m.back -> back()
                    kids != null -> {
                        val sub = kids()
                        if (sub != null) swap(sub)
                    }
                    else -> {
                        close(true)
                        m.action?.invoke()
                    }
                }
            }
        }
        return r
    }

    private fun fadeRows(then: () -> Unit) {
        val col = column ?: return
        for (i in 0 until col.childCount) {
            col.getChildAt(i).animate().alpha(0f).translationY(dp(10).toFloat()).setStartDelay(0).setDuration(90).start()
        }
        col.postDelayed({ if (overlay != null && !closing) then() }, 100)
    }

    /** Slides the current rows out and the new list in. The old list is kept so Back can return to it. */
    private fun swap(next: List<DialItem>) {
        stack.add(current)
        fadeRows {
            current = next
            fill(next, false)
        }
    }

    /** One step back: to the previous list, or closes when already at the top. */
    fun back() {
        if (closing || overlay == null) return
        if (stack.isEmpty()) {
            close(true)
            return
        }
        val prev = stack.removeAt(stack.size - 1)
        fadeRows {
            current = prev
            fill(prev, false)
        }
    }

    fun close(animate: Boolean) {
        val ov = overlay ?: return
        if (closing) return
        if (!animate) {
            host.removeView(ov)
            overlay = null
            return
        }
        closing = true
        val col = column
        if (col != null) {
            for (i in 0 until col.childCount) {
                val fromBottom = col.childCount - 1 - i
                col.getChildAt(i).animate().alpha(0f).translationY(dp(20).toFloat()).scaleX(0.85f).scaleY(0.85f)
                    .setStartDelay(fromBottom * 14L).setDuration(140).setInterpolator(DecelerateInterpolator()).start()
            }
        }
        fab?.animate()?.rotation(90f)?.scaleX(0.6f)?.scaleY(0.6f)?.alpha(0f)?.setDuration(180)?.start()
        scrim?.animate()?.alpha(0f)?.setDuration(200)?.withEndAction {
            host.removeView(ov)
            overlay = null
            closing = false
        }?.start()
    }

    fun dismiss(animate: Boolean) = close(animate)
}
