package com.concerto.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.text.TextPaint
import android.view.MotionEvent
import android.view.View

/**
 * The Home and Project tabs with the Audio setup, Share audio and Find plugins actions in the
 * middle and undo and redo on the right. Drawn by hand so its size and position are exact.
 *
 * Ids passed to onTap: 0 Home, 1 Project, 2 Audio setup, 3 Share audio, 4 Find plugins, 5 Undo, 6 Redo,
 * 7 the Workspace dropdown.
 */
class TabsBar(ctx: Context) : View(ctx) {
    var onTap: ((Int) -> Unit)? = null

    var homeActive = false
        set(v) {
            field = v
            invalidate()
        }

    /** Name shown in the Workspace dropdown. */
    var workspaceName = "Simple"
        set(v) {
            field = v
            invalidate()
        }

    private val dens = resources.displayMetrics.density
    private fun dp(v: Float) = v * dens

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val txt = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val icons = listOf(
        R.drawable.ic_gear, R.drawable.ic_cloud, R.drawable.ic_plug, R.drawable.ic_undo, R.drawable.ic_redo
    ).map { ctx.getDrawable(it)!!.mutate() }
    private val labels = arrayOf("Audio setup", "Share audio", "Find plugins")
    private val rects = Array(8) { RectF() }
    private var wsLabelX = -1f
    private var down = -1

    /** Left and bottom of the Workspace dropdown, in this view's pixels, for placing its menu. */
    fun workspaceAnchor(): IntArray = intArrayOf(rects[7].left.toInt(), rects[7].bottom.toInt() + dp(2f).toInt())

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), dp(42f).toInt())
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        val wf = w.toFloat()
        val hf = h.toFloat()
        txt.textSize = dp(14f)
        txt.isFakeBoldText = true
        var x = dp(12f)
        for (i in 0..1) {
            val tw = txt.measureText(if (i == 0) "Home" else "Project")
            rects[i].set(x, 0f, x + tw + dp(24f), hf)
            x = rects[i].right
        }
        var rx = wf - dp(12f)
        for (i in 6 downTo 5) {
            rects[i].set(rx - dp(34f), (hf - dp(34f)) / 2f, rx, (hf + dp(34f)) / 2f)
            rx -= dp(34f)
        }
        txt.isFakeBoldText = false
        val widths = FloatArray(3) { dp(18f) + dp(6f) + txt.measureText(labels[it]) + dp(18f) }
        val total = widths.sum() + dp(8f)
        // Workspace dropdown to the left of undo and redo. The "Workspace" label and some of the
        // box give way when the screen is too narrow for everything.
        val labelW = txt.measureText("Workspace")
        val full = dp(150f) + dp(8f) + labelW + dp(16f)
        val showLabel = rx - x - full >= total + dp(16f)
        val bw = if (showLabel) dp(150f) else dp(120f)
        val wr = rx - dp(8f)
        rects[7].set(wr - bw, (hf - dp(30f)) / 2f, wr, (hf + dp(30f)) / 2f)
        wsLabelX = if (showLabel) rects[7].left - dp(8f) - labelW else -1f
        rx = (if (showLabel) wsLabelX else rects[7].left) - dp(8f)
        // Centered on the screen itself. It only slides over if the tabs or the Workspace box are in the way.
        var cx = wf / 2f - total / 2f
        cx = cx.coerceAtMost(rx - total).coerceAtLeast(x + dp(8f))
        for (j in 0..2) {
            rects[2 + j].set(cx, (hf - dp(32f)) / 2f, cx + widths[j], (hf + dp(32f)) / 2f)
            cx += widths[j] + dp(4f)
        }
    }

    /** Where a tab or action sits, for menus that open under it. */
    fun rectOf(id: Int): RectF = RectF(rects[id])

    private fun baseline(cy: Float): Float = cy - (txt.descent() + txt.ascent()) / 2f

    private fun icon(c: Canvas, idx: Int, cx: Float, cy: Float) {
        val d = icons[idx]
        val h = dp(9f)
        d.setBounds((cx - h).toInt(), (cy - h).toInt(), (cx + h).toInt(), (cy + h).toInt())
        d.setTint(C.TEXT)
        d.draw(c)
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        fill.style = Paint.Style.FILL
        fill.color = C.PANEL
        c.drawRect(0f, 0f, w, h, fill)

        if (down in 2..6) {
            val r = rects[down]
            fill.color = C.LINE
            c.drawRoundRect(r, dp(5f), dp(5f), fill)
        }

        // Home and Project
        txt.textSize = dp(14f)
        txt.isFakeBoldText = true
        txt.textAlign = Paint.Align.LEFT
        txt.color = if (homeActive) C.TEXT else C.DIM
        c.drawText("Home", rects[0].left + dp(12f), baseline(h / 2f - dp(1f)), txt)
        txt.color = if (homeActive) C.DIM else C.TEXT
        c.drawText("Project", rects[1].left + dp(12f), baseline(h / 2f - dp(1f)), txt)
        fill.color = C.ACC
        val under = rects[if (homeActive) 0 else 1]
        c.drawRect(under.left, h - dp(2f), under.right, h, fill)

        // Audio setup, Share audio, Find plugins
        txt.isFakeBoldText = false
        txt.color = C.TEXT
        for (j in 0..2) {
            val r = rects[2 + j]
            icon(c, j, r.left + dp(9f) + dp(9f), r.centerY())
            c.drawText(labels[j], r.left + dp(9f) + dp(18f) + dp(6f), baseline(r.centerY()), txt)
        }

        // Workspace dropdown
        txt.textSize = dp(14f)
        txt.color = C.TEXT
        txt.textAlign = Paint.Align.LEFT
        if (wsLabelX >= 0f) c.drawText("Workspace", wsLabelX, baseline(h / 2f), txt)
        val wr = rects[7]
        fill.style = Paint.Style.FILL
        fill.color = C.BG
        c.drawRoundRect(wr, dp(5f), dp(5f), fill)
        fill.style = Paint.Style.STROKE
        fill.strokeWidth = dp(1f)
        fill.color = if (down == 7) C.ACC else C.LINE
        c.drawRoundRect(wr, dp(5f), dp(5f), fill)
        fill.style = Paint.Style.FILL
        c.drawText(workspaceName, wr.left + dp(10f), baseline(wr.centerY()), txt)
        txt.color = C.DIM
        txt.textAlign = Paint.Align.CENTER
        c.drawText("\u25BE", wr.right - dp(13f), baseline(wr.centerY()), txt)
        txt.textAlign = Paint.Align.LEFT

        // undo and redo
        icon(c, 3, rects[5].centerX(), rects[5].centerY())
        icon(c, 4, rects[6].centerX(), rects[6].centerY())
    }

    private fun indexAt(x: Float, y: Float): Int {
        for (i in rects.indices) if (i != 1 && rects[i].contains(x, y)) return i
        return if (rects[1].contains(x, y)) 1 else -1
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                down = indexAt(e.x, e.y)
                invalidate()
                return down >= 0
            }
            MotionEvent.ACTION_UP -> {
                val hit = indexAt(e.x, e.y)
                val was = down
                down = -1
                invalidate()
                if (was >= 0 && hit == was) onTap?.invoke(was)
            }
            MotionEvent.ACTION_CANCEL -> {
                down = -1
                invalidate()
            }
        }
        return true
    }
}
