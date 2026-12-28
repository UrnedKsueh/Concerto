package com.concerto.app

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.graphics.drawable.ShapeDrawable
import android.graphics.drawable.shapes.OvalShape
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

private fun Context.px(v: Float): Int = (v * resources.displayMetrics.density + 0.5f).toInt()

private fun pill(ctx: Context): GradientDrawable = GradientDrawable().apply {
    setColor(C.PANEL)
    cornerRadius = ctx.px(28f).toFloat()
    setStroke(ctx.px(1f), C.LINE)
}

/**
 * A short message with an Undo button, shown after something is deleted. It goes away by itself after a few seconds,
 * and it is replaced if another one comes.
 */
class UndoToast(private val ctx: Context, private val host: FrameLayout) {
    private var view: View? = null
    private val gone = Runnable { dismiss() }

    /** [bottom] is how far above the bottom of the screen it sits, in dp, so it clears the controls. */
    fun show(message: String, bottom: Float, onUndo: () -> Unit) {
        dismiss()
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = pill(ctx)
            elevation = ctx.px(6f).toFloat()
            setPadding(ctx.px(18f), 0, ctx.px(6f), 0)
            alpha = 0f
        }
        row.addView(TextView(ctx).apply {
            text = message
            textSize = 14f
            setTextColor(C.TEXT)
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ctx.px(48f)))
        row.addView(TextView(ctx).apply {
            text = "Undo"
            textSize = 14f
            setTextColor(C.ACC)
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            gravity = Gravity.CENTER
            setPadding(ctx.px(16f), 0, ctx.px(16f), 0)
            setOnClickListener {
                dismiss()
                onUndo()
            }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ctx.px(48f)))
        host.addView(row, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
            bottomMargin = ctx.px(bottom)
        })
        view = row
        row.animate().alpha(1f).setDuration(160).start()
        row.postDelayed(gone, 5000)
    }

    fun dismiss() {
        val v = view ?: return
        view = null
        v.removeCallbacks(gone)
        v.animate().alpha(0f).setDuration(140).withEndAction { host.removeView(v) }.start()
    }
}

/**
 * A row of one-tap clip actions that floats above the controls on a phone while a clip is selected. The More button
 * opens the full clip menu.
 */
class ClipBar(
    private val ctx: Context,
    private val host: FrameLayout,
    private val actions: Actions
) {
    class Actions(
        val split: () -> Unit,
        val cut: () -> Unit,
        val copy: () -> Unit,
        val paste: () -> Unit,
        val duplicate: () -> Unit,
        val delete: () -> Unit,
        val more: () -> Unit
    )

    private val bar = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        background = pill(ctx)
        elevation = ctx.px(6f).toFloat()
        setPadding(ctx.px(6f), ctx.px(4f), ctx.px(6f), ctx.px(4f))
        visibility = View.GONE
    }
    private var pasteBtn: ImageView? = null
    private var added = false

    init {
        add(R.drawable.ic_split, C.TEXT, actions.split)
        add(R.drawable.ic_cut, C.TEXT, actions.cut)
        add(R.drawable.ic_copy, C.TEXT, actions.copy)
        pasteBtn = add(R.drawable.ic_paste, C.TEXT, actions.paste)
        add(R.drawable.ic_duplicate, C.TEXT, actions.duplicate)
        add(R.drawable.ic_trash, 0xFFFF6B6B.toInt(), actions.delete)
        add(R.drawable.ic_more, C.TEXT, actions.more)
    }

    private fun add(res: Int, tint: Int, onTap: () -> Unit): ImageView {
        val b = ImageView(ctx).apply {
            setImageResource(res)
            setColorFilter(tint)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            val pad = ctx.px(11f)
            setPadding(pad, pad, pad, pad)
            isClickable = true
            background = RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), null, ShapeDrawable(OvalShape()))
            setOnClickListener { onTap() }
        }
        bar.addView(b, LinearLayout.LayoutParams(ctx.px(44f), ctx.px(44f)))
        return b
    }

    /** Shows or hides the bar. Paste is dimmed when there is nothing to paste. [bottom] is the gap above the bottom, in dp. */
    fun set(visible: Boolean, canPaste: Boolean, bottom: Float) {
        if (!added) {
            host.addView(bar, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
                bottomMargin = ctx.px(bottom)
            })
            added = true
        }
        (bar.layoutParams as FrameLayout.LayoutParams).bottomMargin = ctx.px(bottom)
        pasteBtn?.alpha = if (canPaste) 1f else 0.35f
        bar.visibility = if (visible) View.VISIBLE else View.GONE
    }
}
