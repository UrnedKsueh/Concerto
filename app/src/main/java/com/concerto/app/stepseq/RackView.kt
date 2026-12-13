package com.concerto.app.stepseq

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.text.TextPaint
import android.text.TextUtils
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.widget.OverScroller
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

class RackView(ctx: Context) : View(ctx) {
    var pattern: Pattern = Pattern()
        set(v) { field = v; if (sel >= v.channels.size) sel = 0; relayout() }
    var sel = 0
    var snap = 1.0
    var playStep = -1.0

    var onBeforeEdit: (() -> Unit)? = null
    var onEdited: (() -> Unit)? = null
    var onSelect: ((Int) -> Unit)? = null
    var onAdd: (() -> Unit)? = null
    var onChannelMenu: ((Int) -> Unit)? = null
    var onPreview: ((Int) -> Unit)? = null

    private val d = resources.displayMetrics.density
    private val rulerH = 22f * d
    private val clipH = 5f * d
    private val rowH = 44f * d
    private val addH = 42f * d
    private val sbH = 14f * d
    private val botH = sbH + 8f * d
    private val leftW = 166f * d
    private val margin = 8f * d
    private var ox = 0f
    private var oy = 0f

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val txt = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private val scroller = OverScroller(ctx)
    private var vt: VelocityTracker? = null

    private val slop = ViewConfiguration.get(ctx).scaledTouchSlop
    private val NONE = 0
    private val LED = 1
    private val KNOB1 = 2
    private val KNOB2 = 3
    private val PICK = 4
    private val NAME = 5
    private val SCROLL = 6
    private val MOVE = 7
    private val RESIZE = 8
    private val ADD = 9
    private val SBAR = 10
    private var mode = NONE
    private var axis = 0
    private var row = -1
    private var downX = 0f
    private var downY = 0f
    private var lastX = 0f
    private var lastY = 0f
    private var moved = false
    private var editing = false
    private var longFired = false
    private var startVal = 0f
    private var hit: Note? = null
    private var startStep = 0.0
    private var startRow = 0

    private val longRun = Runnable {
        if (mode == NAME && !moved && row >= 0) {
            longFired = true
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            onChannelMenu?.invoke(row)
        }
    }

    fun relayout() {
        clampScroll()
        requestLayout()
        invalidate()
    }

    private fun gl() = margin + leftW
    private fun gr() = width - margin
    private fun gt() = rulerH + clipH
    private fun vh() = max(0f, height - gt() - botH)
    private fun contentH() = rowH * pattern.channels.size + addH
    private fun stride() = max(26f * d, (gr() - gl()) / 16f)
    private fun maxOx() = max(0f, pattern.totalSteps() * stride() - (gr() - gl()))
    private fun maxOy() = max(0f, contentH() - vh())

    private fun clampScroll() {
        ox = ox.coerceIn(0f, maxOx())
        oy = oy.coerceIn(0f, maxOy())
    }

    /** Scroll so the start of the given bar (0 based) is at the left edge. */
    fun scrollToBar(bar: Int) {
        ox = bar * STEPS_PER_BAR * stride()
        clampScroll()
        invalidate()
    }

    /** Scroll so the channel row is fully visible. */
    fun scrollToRow(i: Int) {
        val top = i * rowH
        val bottom = top + rowH + (if (i == pattern.channels.size - 1) addH else 0f)
        if (top < oy) oy = top else if (bottom > oy + vh()) oy = bottom - vh()
        clampScroll()
        invalidate()
    }

    /** Keeps the playhead on screen while playing a pattern that is longer than the view. */
    fun follow() {
        if (mode != NONE || !scroller.isFinished || playStep < 0.0) return
        val x = (playStep * stride()).toFloat()
        val gw = gr() - gl()
        if (x < ox || x > ox + gw - 16f * d) {
            ox = x - 12f * d
            clampScroll()
        }
    }

    override fun onMeasure(wSpec: Int, hSpec: Int) {
        val want = (gt() + contentH() + botH).toInt()
        val size = MeasureSpec.getSize(hSpec)
        val h = when (MeasureSpec.getMode(hSpec)) {
            MeasureSpec.EXACTLY -> size
            MeasureSpec.AT_MOST -> min(want, size)
            else -> want
        }
        setMeasuredDimension(MeasureSpec.getSize(wSpec), h)
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        clampScroll()
    }

    override fun computeScroll() {
        if (scroller.computeScrollOffset()) {
            ox = scroller.currX.toFloat()
            oy = scroller.currY.toFloat()
            clampScroll()
            postInvalidateOnAnimation()
        }
    }

    private fun centerY(cy: Float): Float = cy - (txt.ascent() + txt.descent()) / 2f

    private fun knob(c: Canvas, cx: Float, cy: Float, v: Double) {
        val r = 7.5f * d
        fill.color = C.KNOB
        c.drawCircle(cx, cy, r, fill)
        stroke.color = C.KNOBEDGE
        stroke.strokeWidth = 1.2f * d
        c.drawCircle(cx, cy, r, stroke)
        val a = Math.toRadians(135.0 + 270.0 * v.coerceIn(0.0, 1.0))
        stroke.color = C.TEXT
        stroke.strokeWidth = 1.6f * d
        c.drawLine(cx, cy, cx + (r * 0.85 * cos(a)).toFloat(), cy + (r * 0.85 * sin(a)).toFloat(), stroke)
    }

    override fun onDraw(c: Canvas) {
        val gl = gl()
        val gr = gr()
        val st = stride()
        val chs = pattern.channels
        val total = pattern.totalSteps()
        val gt = gt()
        val vh = vh()
        val gw = gr - gl
        val first = max(0, (ox / st).toInt())
        val last = min(total, ((ox + gw) / st).toInt() + 1)
        val rowsBottom = max(gt, min(gt + vh, gt + rowH * chs.size - oy))

        // note grid
        c.save()
        c.clipRect(gl, gt, gr, gt + vh)
        for ((r, _) in chs.withIndex()) {
            val top = gt + r * rowH - oy
            if (top + rowH < gt || top > gt + vh) continue
            fill.color = if (r == sel) C.ROWSEL else if (r % 2 == 0) C.ROWA else C.ROWB
            c.drawRect(gl, top, gr, top + rowH, fill)
            fill.color = C.ROWLINE
            c.drawRect(gl, top + rowH - 1f, gr, top + rowH, fill)
        }
        fill.color = C.BARSHADE
        var b = first / STEPS_PER_BAR
        while (b * STEPS_PER_BAR < last) {
            if (b % 2 == 1) {
                val x1 = gl + b * STEPS_PER_BAR * st - ox
                c.drawRect(x1, gt, x1 + STEPS_PER_BAR * st, rowsBottom, fill)
            }
            b++
        }
        for (i in first..last) {
            val x = gl + i * st - ox
            val bar = i % STEPS_PER_BAR == 0
            val beat = i % 4 == 0
            fill.color = if (bar) C.BARLINE else if (beat) C.BEATLINE else C.STEPLINE
            c.drawRect(x, gt, x + (if (bar) 2f else 1f), rowsBottom, fill)
        }
        for ((r, ch) in chs.withIndex()) {
            val top = gt + r * rowH - oy
            if (top + rowH < gt || top > gt + vh) continue
            val col = if (ch.mute) C.MUTED else C.KIND[ch.kind.coerceIn(0, C.KIND.size - 1)]
            for (n in ch.notes) {
                val x1 = gl + (n.step * st).toFloat() - ox
                val x2 = x1 + (n.len * st).toFloat()
                if (x2 < gl || x1 > gr) continue
                rect.set(x1 + 1f, top + 7f * d, x2 - 1f, top + rowH - 7f * d)
                fill.color = col
                c.drawRoundRect(rect, 3f * d, 3f * d, fill)
            }
        }
        c.restore()

        // ruler and the bar length strip
        c.save()
        c.clipRect(gl, 0f, gr, gt)
        fill.color = C.RULER
        c.drawRect(gl, 0f, gr, gt, fill)
        txt.textSize = 10.5f * d
        txt.color = C.DIM
        txt.textAlign = Paint.Align.LEFT
        for (i in first..last) {
            val x = gl + i * st - ox
            val bar = i % STEPS_PER_BAR == 0
            val beat = i % 4 == 0
            fill.color = if (bar) C.BARLINE else if (beat) C.BEATLINE else C.STEPLINE
            c.drawRect(x, if (beat) 3f * d else rulerH - 5f * d, x + (if (bar) 2f else 1f), rulerH, fill)
            if (beat && i < total) {
                val bn = i / STEPS_PER_BAR + 1
                val label = if (bar) bn.toString() else bn.toString() + "." + (i % STEPS_PER_BAR / 4 + 1)
                txt.color = if (bar) C.TEXT else C.DIM
                c.drawText(label, x + 4f * d, rulerH - 7f * d, txt)
            }
        }
        fill.color = C.CLIP
        c.drawRect(gl - ox, rulerH, gl + total * st - ox, gt, fill)
        c.restore()

        if (playStep >= 0.0) {
            val x = gl + (playStep * st).toFloat() - ox
            if (x >= gl && x <= gr) {
                c.save()
                c.clipRect(gl, 0f, gr, gt + vh)
                fill.color = C.HEAD
                c.drawRect(x - 0.75f * d, rulerH, x + 0.75f * d, rowsBottom, fill)
                c.drawCircle(x, rulerH - 4f * d, 3f * d, fill)
                c.restore()
            }
        }

        // channel controls on the left
        c.save()
        c.clipRect(0f, gt, gl, gt + vh)
        for ((r, ch) in chs.withIndex()) {
            val top = gt + r * rowH - oy
            if (top + rowH < gt || top > gt + vh) continue
            val cy = top + rowH / 2f
            val on = r == sel
            fill.color = if (ch.mute) C.LEDOFF else C.LEDON
            c.drawCircle(margin + 11f * d, cy, 3.5f * d, fill)
            knob(c, margin + 30f * d, cy, ch.vol.toDouble())
            knob(c, margin + 50f * d, cy, (ch.pan + 1f) / 2.0)
            fill.color = C.NUMBOX
            rect.set(margin + 62f * d, top + 10f * d, margin + 82f * d, top + rowH - 10f * d)
            c.drawRoundRect(rect, 4f * d, 4f * d, fill)
            txt.textSize = 10.5f * d
            txt.color = C.DIM
            txt.textAlign = Paint.Align.CENTER
            c.drawText((r + 1).toString(), rect.centerX(), centerY(cy), txt)
            fill.color = if (on) C.NAMESEL else C.NAMEBTN
            rect.set(margin + 86f * d, top + 8f * d, margin + 148f * d, top + rowH - 8f * d)
            c.drawRoundRect(rect, 5f * d, 5f * d, fill)
            txt.textSize = 11f * d
            txt.color = C.TEXT
            val label = TextUtils.ellipsize(ch.name, txt, rect.width() - 8f * d, TextUtils.TruncateAt.END).toString()
            c.drawText(label, rect.centerX(), centerY(cy), txt)
            if (ch.kind == SAMPLE) {
                fill.color = C.KIND[SAMPLE]
                c.drawRect(rect.left + 3f * d, rect.bottom - 3.5f * d, rect.right - 3f * d, rect.bottom - 2f * d, fill)
            }
            stroke.color = if (on) C.LEDON else C.METER
            stroke.strokeWidth = 1.5f * d
            rect.set(margin + 153f * d, cy - 9f * d, margin + 158f * d, cy + 9f * d)
            c.drawRoundRect(rect, 2f * d, 2f * d, stroke)
        }
        val addTop = gt + rowH * chs.size - oy
        if (addTop < gt + vh && addTop + addH > gt) {
            fill.color = C.FIELD
            rect.set(margin + 4f * d, addTop + 6f * d, margin + 150f * d, addTop + addH - 6f * d)
            c.drawRoundRect(rect, 8f * d, 8f * d, fill)
            stroke.color = C.EDGE
            stroke.strokeWidth = 1f * d
            c.drawRoundRect(rect, 8f * d, 8f * d, stroke)
            txt.textSize = 12.5f * d
            txt.color = C.TEXT
            txt.textAlign = Paint.Align.CENTER
            c.drawText("+  Add channel", rect.centerX(), centerY(rect.centerY()), txt)
        }
        c.restore()

        // vertical scroll hint
        if (maxOy() > 0f) {
            val th = max(24f * d, vh * vh / contentH())
            val ty = gt + (vh - th) * (oy / maxOy())
            fill.color = C.SBTHUMB
            rect.set(gr - 4f * d, ty, gr - 1.5f * d, ty + th)
            c.drawRoundRect(rect, 1.5f * d, 1.5f * d, fill)
        }

        // horizontal scroll bar
        val sy = height - botH + 4f * d
        fill.color = C.SBTRACK
        rect.set(gl, sy, gr, sy + 7f * d)
        c.drawRoundRect(rect, 3.5f * d, 3.5f * d, fill)
        val content = total * st
        val thumbW = if (content > gw) max(24f * d, gw * gw / content) else gw
        val room = max(0f, gw - thumbW)
        val mox = maxOx()
        val tx = gl + (if (mox > 0f) room * ox / mox else 0f)
        fill.color = C.SBTHUMB
        rect.set(tx, sy, tx + thumbW, sy + 7f * d)
        c.drawRoundRect(rect, 3.5f * d, 3.5f * d, fill)
    }

    private fun stepAt(x: Float): Double = ((x - gl() + ox) / stride()).toDouble()

    private fun choose(r: Int) {
        if (r != sel) {
            sel = r
            onSelect?.invoke(r)
        }
    }

    private fun applyBar(x: Float) {
        val gw = gr() - gl()
        val content = pattern.totalSteps() * stride()
        val mox = maxOx()
        if (mox <= 0f) return
        val thumbW = max(24f * d, gw * gw / content)
        val f = ((x - gl() - thumbW / 2f) / (gw - thumbW)).coerceIn(0f, 1f)
        ox = f * mox
        invalidate()
    }

    private fun noteAt(ch: Channel, s: Double): Note? {
        for (i in ch.notes.indices.reversed()) {
            val n = ch.notes[i]
            if (s >= n.step && s < n.step + n.len) return n
        }
        return null
    }

    private fun doMove(n: Note, x: Float, y: Float) {
        val total = pattern.totalSteps().toDouble()
        val ds = (((x - downX) / stride()) / snap).roundToInt() * snap
        val ns = (startStep + ds).coerceIn(0.0, max(0.0, total - n.len))
        val dr = ((y - downY) / rowH).roundToInt()
        val nr = (startRow + dr).coerceIn(0, pattern.channels.size - 1)
        if (ns != n.step || nr != row) {
            if (!editing) {
                onBeforeEdit?.invoke()
                editing = true
            }
            if (nr != row) {
                pattern.channels[row].notes.remove(n)
                pattern.channels[nr].notes.add(n)
                row = nr
                choose(nr)
                onPreview?.invoke(nr)
            }
            n.step = ns
            invalidate()
        }
    }

    private fun doResize(n: Note, x: Float) {
        val total = pattern.totalSteps().toDouble()
        val end = (stepAt(x) / snap).roundToInt() * snap
        val nl = (end - n.step).coerceIn(snap, max(snap, total - n.step))
        if (nl != n.len) {
            if (!editing) {
                onBeforeEdit?.invoke()
                editing = true
            }
            n.len = nl
            invalidate()
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        val x = e.x
        val y = e.y
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                scroller.forceFinished(true)
                vt?.recycle()
                vt = VelocityTracker.obtain()
                vt?.addMovement(e)
                downX = x
                downY = y
                lastX = x
                lastY = y
                moved = false
                editing = false
                longFired = false
                mode = NONE
                axis = 0
                row = -1
                hit = null
                val n = pattern.channels.size
                val gt = gt()
                if (y >= height - botH) {
                    mode = SBAR
                    applyBar(x)
                } else if (y < gt) {
                    if (x >= gl()) { mode = SCROLL; axis = 1 }
                } else {
                    val cy = y - gt + oy
                    if (cy >= n * rowH) {
                        if (cy < n * rowH + addH) mode = ADD
                        else { mode = SCROLL; axis = if (x < gl()) 2 else 0 }
                    } else {
                        row = (cy / rowH).toInt().coerceIn(0, n - 1)
                        val ch = pattern.channels[row]
                        if (x >= gl()) {
                            choose(row)
                            val note = noteAt(ch, stepAt(x))
                            if (note != null) {
                                hit = note
                                startStep = note.step
                                startRow = row
                                val noteW = (note.len * stride()).toFloat()
                                val right = gl() + (note.step * stride()).toFloat() - ox + noteW
                                mode = if (x > right - min(16f * d, noteW * 0.4f)) RESIZE else MOVE
                            } else {
                                mode = SCROLL
                            }
                        } else {
                            when {
                                x < margin + 22f * d -> mode = LED
                                x < margin + 40f * d -> { mode = KNOB1; startVal = ch.vol }
                                x < margin + 60f * d -> { mode = KNOB2; startVal = ch.pan }
                                x < margin + 84f * d -> mode = PICK
                                x < margin + 150f * d -> { mode = NAME; postDelayed(longRun, 550) }
                                else -> mode = PICK
                            }
                        }
                    }
                }
                invalidate()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                vt?.addMovement(e)
                if (!moved && (abs(x - downX) > slop || abs(y - downY) > slop)) {
                    moved = true
                    removeCallbacks(longRun)
                    if (mode == ADD || mode == NAME || mode == PICK) {
                        mode = SCROLL
                        axis = 2
                    }
                }
                when (mode) {
                    SCROLL -> if (moved) {
                        if (axis != 2) ox -= x - lastX
                        if (axis != 1) oy -= y - lastY
                        clampScroll()
                        invalidate()
                    }
                    SBAR -> applyBar(x)
                    MOVE -> {
                        val note = hit
                        if (note != null && moved) doMove(note, x, y)
                    }
                    RESIZE -> {
                        val note = hit
                        if (note != null && moved) doResize(note, x)
                    }
                    KNOB1, KNOB2 -> if (moved) {
                        if (!editing) {
                            onBeforeEdit?.invoke()
                            editing = true
                        }
                        val ch = pattern.channels[row]
                        val dv = (downY - y) / (110f * d)
                        if (mode == KNOB1) ch.vol = (startVal + dv).coerceIn(0f, 1f)
                        else ch.pan = (startVal + dv * 2f).coerceIn(-1f, 1f)
                        invalidate()
                    }
                }
                lastX = x
                lastY = y
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(longRun)
                val up = e.actionMasked == MotionEvent.ACTION_UP
                vt?.addMovement(e)
                if (mode == SCROLL && moved && up) {
                    vt?.computeCurrentVelocity(1000)
                    val vx = if (axis == 2) 0f else -(vt?.xVelocity ?: 0f)
                    val vy = if (axis == 1) 0f else -(vt?.yVelocity ?: 0f)
                    scroller.fling(ox.toInt(), oy.toInt(), vx.toInt(), vy.toInt(), 0, maxOx().toInt(), 0, maxOy().toInt())
                    postInvalidateOnAnimation()
                }
                vt?.recycle()
                vt = null
                if (up && !moved) {
                    when (mode) {
                        SCROLL -> if (row >= 0 && x >= gl()) {
                            val total = pattern.totalSteps().toDouble()
                            val s = floor(stepAt(x) / snap) * snap
                            if (s >= 0.0 && s < total) {
                                onBeforeEdit?.invoke()
                                pattern.channels[row].notes.add(Note(ROOT, s, min(snap, total - s), 100))
                                editing = true
                                onPreview?.invoke(row)
                            }
                        }
                        MOVE -> {
                            val note = hit
                            if (note != null && row >= 0) {
                                onBeforeEdit?.invoke()
                                pattern.channels[row].notes.remove(note)
                                editing = true
                            }
                        }
                        LED -> {
                            onBeforeEdit?.invoke()
                            val ch = pattern.channels[row]
                            ch.mute = !ch.mute
                            editing = true
                            choose(row)
                        }
                        KNOB1, KNOB2, PICK -> choose(row)
                        NAME -> if (!longFired) {
                            choose(row)
                            onPreview?.invoke(row)
                        }
                        ADD -> onAdd?.invoke()
                    }
                }
                if (editing) onEdited?.invoke()
                mode = NONE
                hit = null
                invalidate()
                return true
            }
        }
        return super.onTouchEvent(e)
    }
}
