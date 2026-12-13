package com.concerto.app.pianoroll

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.text.TextPaint
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.ViewConfiguration
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * The note grid, drawn by hand. Tap empty space to add a note, or press and hold empty space and drag right to
 * set the note's length while you place it. Drag a note to move it, drag its right end (the grip on the selected
 * note) to change its length, press and hold a note to delete it, drag empty space to scroll, pinch to zoom.
 * Tap the ruler to set where playback starts. Hold a piano key to play it: it sustains until you let go.
 * Pressing, moving or sizing a note in the grid sounds it for as long as your finger is down.
 */
class PianoRollView(ctx: Context) : View(ctx) {
    var pattern: Pattern = Pattern()
        set(v) { field = v; selected = null; clampScroll(); invalidate() }
    /** Grid and snap size in beats. */
    var snap = 0.25
        set(v) { field = v; invalidate() }
    /** Length of a newly placed note in beats. 0 means the length of the last note that was placed or resized. */
    var noteLen = 0.0
    var selected: Note? = null
    var playBeat = -1.0
    var startBeat = 0.0

    var onBeforeEdit: (() -> Unit)? = null
    var onEdited: (() -> Unit)? = null
    /** A short blip of a note (a tap that adds a note). */
    var onPreview: ((Int) -> Unit)? = null
    /** A note starts sounding and keeps sounding until onHoldOff. Called again with a new pitch to move to another note. */
    var onHoldOn: ((Int) -> Unit)? = null
    var onHoldOff: (() -> Unit)? = null

    private val d = resources.displayMetrics.density
    private val keyW = 58f * d
    private val rulerH = 26f * d
    private val rowH = 22f * d
    private var bw = 56f * d
    private var ox = 0f
    private var oy = 0f
    private var firstLayout = true

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val txt = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private val path = Path()

    private var lastLen = 0.0
    private val slop = ViewConfiguration.get(ctx).scaledTouchSlop

    private val NONE = 0
    private val MOVE = 1
    private val RESIZE = 2
    private val SCROLL = 3
    private val KEY = 4
    private var mode = NONE
    private var downX = 0f
    private var downY = 0f
    private var lastX = 0f
    private var lastY = 0f
    private var moved = false
    private var hit: Note? = null
    private var grab = 0.0
    private var editing = false
    private var scaling = false
    private var ignoreUntilUp = false
    private var placed = false
    private var holding = false
    private var heldPitch = -1
    /** Which rows light up: the key you hold, and the notes under the playhead while playing. */
    private val litNow = BooleanArray(128)

    private fun holdOn(p: Int) {
        holding = true
        heldPitch = p
        onHoldOn?.invoke(p)
        invalidate()
    }

    private fun holdOff() {
        if (!holding) return
        holding = false
        heldPitch = -1
        onHoldOff?.invoke()
        invalidate()
    }

    /** Press and hold on empty space: the note is placed now and the drag that follows sets its length. */
    private val placeHold = Runnable {
        if (mode == SCROLL && !moved && hit == null) {
            val n = placeNote(downX, downY, false)
            if (n != null) {
                hit = n
                mode = RESIZE
                placed = true
                editing = true
                performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            }
        }
    }

    private val longPress = Runnable {
        val h = hit
        if (h != null && !moved && mode != NONE) {
            onBeforeEdit?.invoke()
            pattern.notes.remove(h)
            if (selected === h) selected = null
            hit = null
            mode = NONE
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            invalidate()
            onEdited?.invoke()
        }
    }

    private val scaler = ScaleGestureDetector(ctx, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScaleBegin(detector: ScaleGestureDetector): Boolean {
            scaling = true
            ignoreUntilUp = true
            holdOff()
            removeCallbacks(longPress)
            removeCallbacks(placeHold)
            mode = NONE
            return true
        }

        override fun onScale(detector: ScaleGestureDetector): Boolean {
            val beat = beatAt(detector.focusX)
            bw = (bw * detector.scaleFactor).coerceIn(12f * d, 400f * d)
            ox = (beat * bw - (detector.focusX - keyW)).toFloat()
            clampScroll()
            invalidate()
            return true
        }

        override fun onScaleEnd(detector: ScaleGestureDetector) {
            scaling = false
        }
    })

    private companion object {
        const val MINP = 24
        const val MAXP = 108
        val NAMES = arrayOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")
        fun isBlack(p: Int) = (p % 12) in intArrayOf(1, 3, 6, 8, 10)
        fun name(p: Int) = NAMES[p % 12] + (p / 12 - 1)
        private val LEN_NAMES = listOf(
            0.125 to "1/32", 0.25 to "1/16", 0.375 to "3/32", 0.5 to "1/8", 0.75 to "3/16",
            1.0 to "1/4", 1.5 to "3/8", 2.0 to "1/2", 3.0 to "3/4", 4.0 to "1 bar"
        )
        fun lenLabel(len: Double): String {
            LEN_NAMES.firstOrNull { abs(it.first - len) < 1e-6 }?.let { return it.second }
            return String.format(Locale.US, "%.3f", len).trimEnd('0').trimEnd('.') + " beats"
        }
    }

    private fun rows() = MAXP - MINP + 1
    private fun xOf(beat: Double) = (keyW + beat * bw - ox).toFloat()
    private fun beatAt(x: Float) = (x - keyW + ox) / bw.toDouble()
    private fun yOf(pitch: Int) = rulerH + (MAXP - pitch) * rowH - oy
    private fun pitchAt(y: Float) = (MAXP - floor((y - rulerH + oy) / rowH).toInt()).coerceIn(MINP, MAXP)
    private fun snapRound(b: Double) = Math.round(b / snap) * snap
    private fun snapFloor(b: Double) = floor(b / snap + 1e-9) * snap

    private fun clampScroll() {
        val maxX = max(0f, (pattern.totalBeats() * bw + 4 * bw - (width - keyW)).toFloat())
        val maxY = max(0f, rows() * rowH - (height - rulerH))
        ox = ox.coerceIn(0f, maxX)
        oy = oy.coerceIn(0f, maxY)
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        if (firstLayout && h > 0) {
            firstLayout = false
            oy = (MAXP - 72) * rowH - (h - rulerH) / 2f
        }
        clampScroll()
    }

    /** Keeps the playhead in view while playing. */
    fun follow(beat: Double) {
        val x = xOf(beat)
        if (x < keyW || x > width - 24 * d) {
            ox = (beat * bw - 40 * d).toFloat()
            clampScroll()
        }
    }

    // ---- drawing ----

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        c.drawColor(C.BG)
        c.save()
        c.clipRect(keyW, rulerH, w, h)

        val first = max(0, floor(oy / rowH).toInt())
        val last = min(rows() - 1, ceil((oy + h - rulerH) / rowH).toInt())
        java.util.Arrays.fill(litNow, false)
        if (heldPitch in 0..127) litNow[heldPitch] = true
        if (playBeat >= 0.0) {
            for (n in pattern.notes) {
                if (playBeat >= n.start && playBeat < n.start + n.len && n.pitch in 0..127) litNow[n.pitch] = true
            }
        }
        fill.style = Paint.Style.FILL
        for (row in first..last) {
            val p = MAXP - row
            val y = rulerH + row * rowH - oy
            fill.color = if (isBlack(p)) 0xFF11151C.toInt() else C.LANE
            c.drawRect(keyW, y, w, y + rowH, fill)
            if (litNow[p]) {
                fill.color = 0x2618B4F0
                c.drawRect(keyW, y, w, y + rowH, fill)
            }
            fill.color = if (p % 12 == 0) 0xFF3A4254.toInt() else C.LINE
            c.drawRect(keyW, y + rowH - 1f, w, y + rowH, fill)
        }

        val total = pattern.totalBeats()
        var step = snap
        while (step * bw < 9f * d) step *= 2
        var b = floor(beatAt(keyW) / step) * step
        val endB = min(total, beatAt(w))
        stroke.strokeWidth = 1f
        while (b <= endB + 1e-9) {
            if (b >= 0) {
                val x = xOf(b)
                val isBar = abs(b % pattern.beatsPerBar) < 1e-9
                val isBeat = abs(b % 1.0) < 1e-9
                stroke.color = if (isBar) 0xFF4A5368.toInt() else if (isBeat) 0xFF333B4B.toInt() else 0xFF232A37.toInt()
                c.drawLine(x, rulerH, x, h, stroke)
            }
            b += step
        }
        val endX = xOf(total)
        if (endX < w) {
            fill.color = 0xAA0B0D12.toInt()
            c.drawRect(max(endX, keyW), rulerH, w, h, fill)
            stroke.color = C.DIM
            c.drawLine(endX, rulerH, endX, h, stroke)
        }

        // notes
        for (n in pattern.notes) {
            val x1 = xOf(n.start)
            val x2 = xOf(n.start + n.len)
            if (x2 < keyW || x1 > w) continue
            val y = yOf(n.pitch)
            if (y + rowH < rulerH || y > h) continue
            rect.set(x1 + 1f, y + 1.5f, max(x1 + 4f * d, x2 - 1f), y + rowH - 1.5f)
            val sel = n === selected
            val vel = n.vel.coerceIn(1, 127) / 127f
            val r0 = (0x1C + (0x18 - 0x1C) * vel).toInt()
            val g0 = (0x5A + (0xB4 - 0x5A) * vel).toInt()
            val b0 = (0x78 + (0xF0 - 0x78) * vel).toInt()
            val sounding = playBeat >= n.start && playBeat < n.start + n.len
            fill.color = if (sel) 0xFF9BE3FF.toInt() else if (sounding) 0xFFE6FAFF.toInt() else (0xFF shl 24) or (r0 shl 16) or (g0 shl 8) or b0
            c.drawRoundRect(rect, 3f * d, 3f * d, fill)
            if (sel) {
                stroke.color = 0xFFFFFFFF.toInt()
                stroke.strokeWidth = 1.5f * d
                c.drawRoundRect(rect, 3f * d, 3f * d, stroke)
                if (rect.width() > 16f * d) {
                    // Grip at the right end: drag it to change the length.
                    stroke.color = 0xFF0B0D12.toInt()
                    for (gx in floatArrayOf(rect.right - 5f * d, rect.right - 8.5f * d))
                        c.drawLine(gx, rect.top + 4f * d, gx, rect.bottom - 4f * d, stroke)
                }
                stroke.strokeWidth = 1f
            }
            if (rect.width() > 30f * d) {
                txt.textSize = 10f * d
                txt.color = 0xFF0B0D12.toInt()
                txt.textAlign = Paint.Align.LEFT
                c.drawText(name(n.pitch), rect.left + 4f * d, rect.centerY() + 3.5f * d, txt)
            }
        }

        // length bubble while a note is being sized
        val sizing = hit
        if (mode == RESIZE && editing && sizing != null) {
            val label = lenLabel(sizing.len)
            txt.textSize = 11f * d
            txt.textAlign = Paint.Align.CENTER
            val bw2 = txt.measureText(label) + 14f * d
            val cx = (xOf(sizing.start) + xOf(sizing.start + sizing.len)) / 2f
            val by = max(rulerH + 2f * d, yOf(sizing.pitch) - 24f * d)
            rect.set(cx - bw2 / 2f, by, cx + bw2 / 2f, by + 20f * d)
            fill.color = 0xEE0B0D12.toInt()
            c.drawRoundRect(rect, 5f * d, 5f * d, fill)
            txt.color = C.TEXT
            c.drawText(label, rect.centerX(), rect.centerY() + 4f * d, txt)
        }

        // start marker line and playhead
        if (startBeat > 0.0) {
            stroke.color = 0x8818B4F0.toInt()
            val sx = xOf(startBeat)
            c.drawLine(sx, rulerH, sx, h, stroke)
        }
        if (playBeat >= 0.0) {
            stroke.color = C.TEXT
            stroke.strokeWidth = 1.5f * d
            val px = xOf(playBeat)
            c.drawLine(px, rulerH, px, h, stroke)
            stroke.strokeWidth = 1f
        }
        c.restore()

        // ruler
        fill.color = C.PANEL
        c.drawRect(keyW, 0f, w, rulerH, fill)
        txt.textSize = 11f * d
        txt.color = C.DIM
        txt.textAlign = Paint.Align.LEFT
        var bt = max(0, floor(beatAt(keyW)).toInt())
        while (bt <= total && xOf(bt.toDouble()) < w) {
            val x = xOf(bt.toDouble())
            if (x >= keyW) {
                val bar = bt % pattern.beatsPerBar == 0
                stroke.color = if (bar) C.DIM else C.LINE
                c.drawLine(x, if (bar) 4f * d else rulerH - 8f * d, x, rulerH, stroke)
                if (bar) c.drawText((bt / pattern.beatsPerBar + 1).toString(), x + 4f * d, rulerH - 8f * d, txt)
            }
            bt++
        }
        val sx = xOf(startBeat)
        if (sx >= keyW) {
            path.reset()
            path.moveTo(sx, rulerH)
            path.lineTo(sx - 5f * d, rulerH - 8f * d)
            path.lineTo(sx + 5f * d, rulerH - 8f * d)
            path.close()
            fill.color = C.ACC
            c.drawPath(path, fill)
        }
        if (playBeat >= 0.0) {
            val px = xOf(playBeat)
            if (px >= keyW) {
                fill.color = C.TEXT
                c.drawRect(px - 1f * d, 0f, px + 1f * d, rulerH, fill)
            }
        }
        stroke.color = C.LINE
        c.drawLine(keyW, rulerH, w, rulerH, stroke)

        // piano keys
        c.save()
        c.clipRect(0f, rulerH, keyW, h)
        fill.color = C.PANEL
        c.drawRect(0f, rulerH, keyW, h, fill)
        for (row in first..last) {
            val p = MAXP - row
            val y = rulerH + row * rowH - oy
            val keyOn = litNow[p]
            fill.color = if (isBlack(p)) 0xFFD5DAE5.toInt() else 0xFFF6F8FC.toInt()
            if (keyOn) fill.color = 0xFF7FD8FF.toInt()
            c.drawRect(0f, y, keyW, y + rowH - 1f, fill)
            if (isBlack(p)) {
                fill.color = if (keyOn) C.BLUE else 0xFF222831.toInt()
                c.drawRect(0f, y + 1f, keyW * 0.62f, y + rowH - 2f, fill)
            }
            if (p % 12 == 0) {
                txt.textSize = 10f * d
                txt.color = 0xFF3A4254.toInt()
                txt.textAlign = Paint.Align.RIGHT
                c.drawText(name(p), keyW - 4f * d, y + rowH - 6f * d, txt)
            }
        }
        c.restore()
        fill.color = C.PANEL
        c.drawRect(0f, 0f, keyW, rulerH, fill)
        stroke.color = C.LINE
        c.drawLine(keyW, 0f, keyW, h, stroke)
    }

    // ---- touch ----

    private fun noteAt(x: Float, y: Float): Note? {
        for (i in pattern.notes.indices.reversed()) {
            val n = pattern.notes[i]
            val x1 = xOf(n.start)
            val x2 = max(x1 + 4f * d, xOf(n.start + n.len)) + (if (n === selected) 14f * d else 0f)
            val y1 = yOf(n.pitch)
            if (x >= x1 && x <= x2 && y >= y1 && y <= y1 + rowH) return n
        }
        return null
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        scaler.onTouchEvent(e)
        if (e.actionMasked == MotionEvent.ACTION_DOWN) ignoreUntilUp = false
        if (scaling || e.pointerCount > 1 || ignoreUntilUp) {
            if (e.actionMasked == MotionEvent.ACTION_UP || e.actionMasked == MotionEvent.ACTION_CANCEL) {
                ignoreUntilUp = false
                mode = NONE
                holdOff()
            }
            return true
        }
        val x = e.x
        val y = e.y
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                downX = x; downY = y; lastX = x; lastY = y
                moved = false
                editing = false
                placed = false
                hit = null
                when {
                    y < rulerH && x >= keyW -> mode = NONE
                    x < keyW -> {
                        mode = KEY
                        holdOn(pitchAt(y))
                    }
                    else -> {
                        val n = noteAt(x, y)
                        hit = n
                        if (n != null) {
                            val x2 = xOf(n.start + n.len)
                            val edge = if (n === selected) min(30f * d, (x2 - xOf(n.start)) * 0.5f)
                            else min(18f * d, (x2 - xOf(n.start)) * 0.4f)
                            mode = if (x >= x2 - edge) RESIZE else MOVE
                            grab = beatAt(x) - n.start
                            postDelayed(longPress, 550)
                        } else {
                            mode = SCROLL
                            postDelayed(placeHold, 320)
                        }
                    }
                }
            }
            MotionEvent.ACTION_MOVE -> {
                if (!moved && (abs(x - downX) > slop || abs(y - downY) > slop)) {
                    moved = true
                    removeCallbacks(longPress)
                    removeCallbacks(placeHold)
                    if (mode == KEY) holdOff()
                }
                if (moved) {
                    val n = hit
                    when (mode) {
                        MOVE -> if (n != null) {
                            beginEdit()
                            val total = pattern.totalBeats()
                            val ns = snapRound(beatAt(x) - grab).coerceIn(0.0, max(0.0, total - n.len))
                            val np = pitchAt(y)
                            if (!holding || np != n.pitch) holdOn(np)
                            n.start = ns
                            n.pitch = np
                            selected = n
                        }
                        RESIZE -> if (n != null) {
                            beginEdit()
                            if (!holding) holdOn(n.pitch)
                            val end = snapRound(beatAt(x)).coerceAtMost(pattern.totalBeats())
                            n.len = max(snap, end - n.start).coerceAtMost(pattern.totalBeats() - n.start)
                            selected = n
                        }
                        SCROLL -> {
                            ox -= x - lastX
                            oy -= y - lastY
                            clampScroll()
                        }
                        KEY -> {
                            oy -= y - lastY
                            clampScroll()
                        }
                    }
                    invalidate()
                }
                lastX = x; lastY = y
            }
            MotionEvent.ACTION_UP -> {
                removeCallbacks(longPress)
                removeCallbacks(placeHold)
                holdOff()
                if (placed) {
                    hit?.let { lastLen = it.len }
                    onEdited?.invoke()
                } else if (!moved) {
                    if (downY < rulerH && downX >= keyW) {
                        startBeat = snapFloor(beatAt(downX)).coerceIn(0.0, pattern.totalBeats())
                        invalidate()
                        onEdited?.invoke()
                    } else if (mode == SCROLL) {
                        addNote(downX, downY)
                    } else if (hit != null) {
                        selected = hit
                        invalidate()
                    }
                } else if (editing) {
                    hit?.let { lastLen = it.len }
                    onEdited?.invoke()
                }
                mode = NONE
                hit = null
                placed = false
                invalidate()
            }
            MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(longPress)
                removeCallbacks(placeHold)
                holdOff()
                if (placed) {
                    hit?.let { lastLen = it.len }
                    onEdited?.invoke()
                }
                mode = NONE
                hit = null
                placed = false
                invalidate()
            }
        }
        return true
    }

    private fun beginEdit() {
        if (!editing) {
            editing = true
            onBeforeEdit?.invoke()
        }
    }

    private fun addNote(x: Float, y: Float) {
        placeNote(x, y, true)
    }

    /** Puts a note at the touch point. commit is false while the finger is still down and about to size it. */
    private fun placeNote(x: Float, y: Float, commit: Boolean): Note? {
        val start = snapFloor(beatAt(x))
        val total = pattern.totalBeats()
        if (start < 0.0 || start >= total) return null
        onBeforeEdit?.invoke()
        val base = if (noteLen > 0.0) noteLen else if (lastLen > 0.0) lastLen else snap
        val len = min(base, total - start)
        val n = Note(pitchAt(y), start, len, 100)
        pattern.notes.add(n)
        selected = n
        if (commit) onPreview?.invoke(n.pitch) else holdOn(n.pitch)
        invalidate()
        if (commit) onEdited?.invoke()
        return n
    }

    /** Makes the selected note longer or shorter by whole grid steps. Returns false when no note is selected. */
    fun changeSelectedLength(steps: Int): Boolean {
        val n = selected ?: return false
        val maxLen = pattern.totalBeats() - n.start
        val target = (Math.round(n.len / snap) + steps) * snap
        val nl = target.coerceIn(snap, max(snap, maxLen))
        if (abs(nl - n.len) < 1e-9) return true
        onBeforeEdit?.invoke()
        n.len = nl
        lastLen = nl
        invalidate()
        onEdited?.invoke()
        return true
    }

    fun deleteSelected(): Boolean {
        val s = selected ?: return false
        onBeforeEdit?.invoke()
        pattern.notes.remove(s)
        selected = null
        invalidate()
        onEdited?.invoke()
        return true
    }

    fun zoom(f: Float) {
        val beat = beatAt(keyW + (width - keyW) / 2f)
        bw = (bw * f).coerceIn(12f * d, 400f * d)
        ox = (beat * bw - (width - keyW) / 2f).toFloat()
        clampScroll()
        invalidate()
    }

    /** Sets the velocity of the selected note, 1 to 127. */
    fun setSelectedVelocity(v: Int) {
        selected?.vel = v.coerceIn(1, 127)
        invalidate()
    }
}
