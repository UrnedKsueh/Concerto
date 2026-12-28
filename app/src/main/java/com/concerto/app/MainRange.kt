package com.concerto.app

import com.concerto.app.MainActivity.Piece
import com.concerto.app.MainActivity.RangePiece
import android.Manifest
import android.animation.ValueAnimator
import android.app.Activity
import android.app.AlertDialog
import android.app.Dialog
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.graphics.drawable.StateListDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Build
import android.provider.OpenableColumns
import android.text.InputType
import android.text.TextUtils
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowInsets
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.ScrollView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.io.IOException
import kotlin.math.min

// Editing a selected range. These are extension functions of MainActivity, moved out of MainActivity.kt to keep that file smaller.

// ---- range editing ----

internal fun MainActivity.rangePieces(): List<RangePiece> {
    val a = timeline.selStart
    val b = timeline.selEnd
    val out = ArrayList<RangePiece>()
    for (t in timeline.rangeTracks()) {
        val ti = project.tracks.indexOf(t)
        for (c in t.clips) {
            val ns = maxOf(c.start, a)
            val ne = minOf(c.start + c.dur, b)
            if (ne - ns < 0.0005) continue
            out.add(RangePiece(t, ti, c.copy(0, ns, c.off + (ns - c.start), ne - ns)))
        }
    }
    return out
}

internal fun MainActivity.copyRange(): Boolean {
    val pieces = rangePieces()
    if (pieces.isEmpty()) { toast("No audio in the selection."); return false }
    val a = timeline.selStart
    val base = pieces.minOf { it.trackIdx }
    clipboard = pieces.map {
        Piece(it.trackIdx - base, it.clip.copy(0, it.clip.start - a, it.clip.off, it.clip.dur))
    }
    return true
}

internal fun MainActivity.splitAt(t: Track, time: Double) {
    for (c in t.clips.toList()) {
        if (time > c.start + 0.0005 && time < c.start + c.dur - 0.0005) {
            val c2 = c.copy(project.newId(), time, c.off + (time - c.start), c.start + c.dur - time)
            c.dur = time - c.start
            t.clips.add(c2)
        }
    }
}

/**
 * One undo step. Cuts the tracks at both ends of the selection, removes what is inside, optionally
 * closes the gap on those tracks, and then adds the given clips.
 */
internal fun MainActivity.commitRange(close: Boolean, add: List<Pair<Track, Clip>>, label: String = "Edit selection") {
    val a = timeline.selStart
    val b = timeline.selEnd
    val tracks = timeline.rangeTracks()
    project.checkpoint(label)
    for (t in tracks) {
        splitAt(t, a)
        splitAt(t, b)
        val gone = t.clips.filter { it.start >= a - 1e-6 && it.start + it.dur <= b + 1e-6 }
        t.clips.removeAll(gone.toSet())
        if (close) for (c in t.clips) if (c.start >= b - 1e-6) c.start -= (b - a)
    }
    for ((t, c) in add) t.clips.add(c)
}

internal fun MainActivity.deleteRange(close: Boolean) {
    if (rangePieces().isEmpty()) { toast("No audio in the selection."); return }
    val a = timeline.selStart
    commitRange(close, emptyList(), if (close) "Delete and close gap" else "Delete")
    timeline.selClip = null
    if (close) {
        timeline.clearRange()
        timeline.head = a
    }
    timeline.refresh()
    refreshUi()
}

internal fun MainActivity.silenceRange() {
    if (!timeline.hasRange) { toast("Long press and drag on a track to select a range first."); return }
    deleteRange(false)
}

internal fun MainActivity.applyRangeEffect(kind: Int) {
    val pieces = rangePieces()
    if (pieces.isEmpty()) { toast("No audio in the selection."); return }
    val a = timeline.selStart
    val b = timeline.selEnd
    val total = ((b - a) * SR).toInt()
    var norm = 1f
    if (kind == 2) {
        val g = pieces.mapNotNull { Effects.normalizeGain(Effects.region(it.clip), Effects.regionRight(it.clip)) }.minOrNull()
        if (g == null) { toast("The selection is silent."); return }
        norm = g
    }
    val outs = ArrayList<Pair<Track, Clip>>()
    for (p in pieces) {
        val c = p.clip
        val src = Effects.region(c)
        if (src.isEmpty()) continue
        val srcR = Effects.regionRight(c)
        val off = ((c.start - a) * SR).toInt()
        val fx: (FloatArray) -> FloatArray = when (kind) {
            0 -> { x -> Effects.fadeIn(x, off, total) }
            1 -> { x -> Effects.fadeOut(x, off, total) }
            2 -> { x -> Effects.scale(x, norm) }
            3 -> { x -> Effects.reverse(x) }
            4 -> { x -> Effects.gain(x, 3.0) }
            5 -> { x -> Effects.gain(x, 6.0) }
            6 -> { x -> Effects.gain(x, -3.0) }
            else -> { x -> Effects.gain(x, -6.0) }
        }
        val out = fx(src)
        val outR = srcR?.let(fx)
        val start = if (kind == 3) a + b - (c.start + c.dur) else c.start
        outs.add(p.track to Clip(project.newId(), out, c.name, start, 0.0, out.size.toDouble() / SR, right = outR, color = c.color))
    }
    if (outs.isEmpty()) { toast("No audio in the selection."); return }
    commitRange(false, outs, effectsLabel(kind))
    timeline.refresh()
    refreshUi()
}

internal fun MainActivity.selectMenu() {
    if (timeline.panOnly) { toast("Turn off pan only to edit."); return }
    val items = arrayOf("All audio", "Selected track", "Selected clip", "Start to playhead", "Playhead to end", "Clear selection")
    dlgBuilder(this).setTitle("Select").setItems(items) { _, i -> selectAction(i) }.show()
}

internal fun MainActivity.selectAction(i: Int) {
    when (i) {
        0 -> if (project.end() <= 0.0) toast("Nothing to select.") else timeline.setRange(0.0, project.end(), null)
        1 -> {
            val t = timeline.selTrack
            val e = t?.clips?.maxOfOrNull { it.start + it.dur } ?: 0.0
            if (t == null || t !in project.tracks) toast("Tap a track header first.")
            else if (e <= 0.0) toast("That track is empty.")
            else timeline.setRange(0.0, e, t)
        }
        2 -> {
            val c = timeline.selClip
            val t = project.findClip(c)
            if (c == null || t == null) toast("Tap a clip to select it first.")
            else timeline.setRange(c.start, c.start + c.dur, t)
        }
        3 -> if (timeline.head <= 0.001) toast("The playhead is at the start.") else timeline.setRange(0.0, timeline.head, null)
        4 -> if (timeline.head >= project.end() - 0.001) toast("The playhead is at the end.") else timeline.setRange(timeline.head, project.end(), null)
        else -> timeline.clearRange()
    }
    refreshUi()
}

internal fun MainActivity.duplicateClip() {
    val c = timeline.selClip
    val t = project.findClip(c)
    if (c == null || t == null) { toast("Tap a clip to select it first."); return }
    project.checkpoint("Duplicate clip")
    val d = c.copy(project.newId(), c.start + c.dur, c.off, c.dur)
    t.clips.add(d)
    timeline.selClip = d
    timeline.refresh()
    refreshUi()
}

/** True when an effect has something to work on. Otherwise a toast says why. */
internal fun MainActivity.effectsReady(): Boolean {
    if (timeline.panOnly) { toast("Turn off pan only to edit."); return false }
    val c = timeline.selClip
    if (!timeline.hasRange && (c == null || project.findClip(c) == null) && !(prefs.applyAllWhenNoSel && project.end() > 0.0)) {
        toast("Tap a clip, or long press and drag to select a range.")
        return false
    }
    return true
}

internal fun MainActivity.effectsLabel(kind: Int): String = arrayOf(
    "Fade in", "Fade out", "Normalize", "Reverse", "Louder 3 dB", "Louder 6 dB", "Quieter 3 dB", "Quieter 6 dB"
).getOrElse(kind) { "Effect" }

internal fun MainActivity.applyEffect(kind: Int) {
    lastEffect = kind
    lastFxRun = null
    noteRecentEffect(effectsLabel(kind))
    if (timeline.hasRange) { applyRangeEffect(kind); return }
    if (project.findClip(timeline.selClip) == null) {
        if (prefs.applyAllWhenNoSel && project.end() > 0.0) {
            timeline.setRange(0.0, project.end(), null)
            applyRangeEffect(kind)
            timeline.clearRange()
            refreshUi()
        }
        return
    }
    val c = timeline.selClip ?: return
    val t = project.findClip(c) ?: return
    val src = Effects.region(c)
    if (src.isEmpty()) { toast("That clip is empty."); return }
    val srcR = Effects.regionRight(c)
    val norm = if (kind == 2) Effects.normalizeGain(src, srcR) else null
    if (kind == 2 && norm == null) { toast("That clip is silent."); return }
    val fx: (FloatArray) -> FloatArray = when (kind) {
        0 -> { a -> Effects.fadeIn(a) }
        1 -> { a -> Effects.fadeOut(a) }
        2 -> { a -> Effects.scale(a, norm!!) }
        3 -> { a -> Effects.reverse(a) }
        4 -> { a -> Effects.gain(a, 3.0) }
        5 -> { a -> Effects.gain(a, 6.0) }
        6 -> { a -> Effects.gain(a, -3.0) }
        else -> { a -> Effects.gain(a, -6.0) }
    }
    val out = fx(src)
    val outR = srcR?.let { fx(it) }
    project.checkpoint(effectsLabel(kind))
    val n = Clip(project.newId(), out, c.name, c.start, 0.0, out.size.toDouble() / SR, right = outR, color = c.color)
    val idx = t.clips.indexOf(c)
    if (idx >= 0) t.clips[idx] = n else t.clips.add(n)
    timeline.selClip = n
    timeline.refresh()
    refreshUi()
}

internal fun MainActivity.undo() {
    if (project.undo()) afterHistory() else toast("Nothing to undo.")
}

internal fun MainActivity.redo() {
    if (project.redo()) afterHistory() else toast("Nothing to redo.")
}

internal fun MainActivity.afterHistory() {
    val c = timeline.selClip
    if (c != null && project.findClip(c) == null) timeline.selClip = null
    val t = timeline.selTrack
    if (t != null && t !in project.tracks) timeline.selTrack = project.tracks.firstOrNull()
    timeline.refresh()
    refreshUi()
}

internal fun MainActivity.toggleGainTool() {
    timeline.gainTool = !timeline.gainTool
    gainBtn?.active = timeline.gainTool
    if (timeline.gainTool && timeline.panOnly) togglePan()
    toast(if (timeline.gainTool) "Clip gain is on. Drag up or down on a clip." else "Clip gain is off.")
    timeline.invalidate()
}

internal fun MainActivity.togglePan() {
    timeline.panOnly = !timeline.panOnly
    if (timeline.panOnly) {
        timeline.selClip = null
        timeline.clearRange()
        toast("Pan only is on. Scrolling won’t change anything.")
    } else {
        toast("Editing is on.")
    }
    refreshUi()
}
