package com.concerto.app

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

// Clip properties, pitch and speed, and sample data. These are extension functions of MainActivity, moved out of MainActivity.kt to keep that file smaller.

// ---- clip properties, pitch and speed ----


internal fun MainActivity.clipProperties(c: Clip) {
    val t = project.findClip(c) ?: return
    val info = "Track: " + t.name + "\nLength: " + fmt3(c.dur) + " s\nChannels: " + (if (c.stereo) "Stereo" else "Mono") +
        "\nSource audio: " + fmt3(c.bufDur) + " s\nPitch: " + trimNum(c.pitch) + " semitones, speed " + trimNum(c.speed) + "%"
    paramDialog(this, "Clip properties", listOf(DField("Name", c.name), DField("Start (seconds)", fmt3(c.start))), "OK", info) { v ->
        val i = t.clips.indexOf(c)
        val n = v[0].ifEmpty { c.name }
        val st = gNum(v[1], c.start, 0.0, 1e7)
        if (i >= 0 && (n != c.name || st != c.start)) {
            project.checkpoint("Clip properties")
            val r = Clip(project.newId(), c.pcm, n, st, c.off, c.dur, c.peaks, c.right, c.peaksR, c.color, c.orig, c.pitch, c.speed, c.tempoLock, c.group, c.gain)
            t.clips[i] = r
            timeline.selClip = r
            timeline.refresh()
            refreshUi()
        }
    }
}

internal fun MainActivity.pitchUntouched(c: Clip) = c.orig != null && c.off < 0.001 && Math.abs(c.dur - c.bufDur) < 0.002

internal fun MainActivity.pitchBase(c: Clip): Clip {
    if (pitchUntouched(c)) return c.orig!!
    val l = Effects.region(c)
    return Clip(c.id, l, c.name, c.start, 0.0, l.size.toDouble() / SR, right = Effects.regionRight(c), color = c.color)
}

internal fun MainActivity.pitchSpeedDialog(c: Clip) {
    paramDialog(this, "Pitch and speed", listOf(
        DField("Pitch (semitones, -24 to 24)", trimNum(c.pitch)), DField("Speed (percent, 25 to 400)", trimNum(c.speed))
    ), "Apply") { v -> applyPitchSpeed(c, gNum(v[0], 0.0, -24.0, 24.0), gNum(v[1], 100.0, 25.0, 400.0)) }
}

internal fun MainActivity.applyPitchSpeed(c: Clip, p: Double, sp: Double) {
    if (project.findClip(c) == null) return
    showBusy("Changing pitch and speed")
    Thread {
        val base = pitchBase(c)
        var l: FloatArray? = null
        var r: FloatArray? = null
        try {
            l = Dsp.glideStretch(base.pcm, sp - 100.0, sp - 100.0, p, p)
            r = base.right?.let { Dsp.glideStretch(it, sp - 100.0, sp - 100.0, p, p) }
            val rr = r
            if (rr != null && rr.size != l.size) r = Dsp.resampleTo(rr, l.size)
        } catch (e: Throwable) {
            l = null
        }
        runOnUiThread {
            hideBusy()
            val t = project.findClip(c)
            val ll = l
            if (t == null || ll == null || ll.isEmpty()) { toast("Pitch and speed failed."); return@runOnUiThread }
            project.checkpoint("Pitch and speed")
            val nc = Clip(project.newId(), ll, c.name, c.start, 0.0, ll.size.toDouble() / SR, right = r, color = c.color,
                orig = base, pitch = p, speed = sp, tempoLock = c.tempoLock, group = c.group)
            t.clips[t.clips.indexOf(c)] = nc
            timeline.selClip = nc
            timeline.refresh()
            refreshUi()
        }
    }.start()
}

internal fun MainActivity.resetPitchSpeed(c: Clip) {
    val t = project.findClip(c) ?: return
    if (!pitchUntouched(c)) { toast("This clip was edited after the change, so the original can’t be restored."); return }
    val b = c.orig!!
    project.checkpoint("Reset pitch and speed")
    val nc = Clip(project.newId(), b.pcm, c.name, c.start, 0.0, b.dur, b.peaks, b.right, b.peaksR, c.color, null, 0.0, 100.0, c.tempoLock, c.group, c.gain)
    t.clips[t.clips.indexOf(c)] = nc
    timeline.selClip = nc
    timeline.refresh()
    refreshUi()
}

internal fun MainActivity.renderPitchSpeed(c: Clip) {
    val t = project.findClip(c) ?: return
    project.checkpoint("Render pitch and speed")
    val nc = Clip(project.newId(), c.pcm, c.name, c.start, c.off, c.dur, c.peaks, c.right, c.peaksR, c.color, null, c.pitch, c.speed, c.tempoLock, c.group, c.gain)
    t.clips[t.clips.indexOf(c)] = nc
    timeline.selClip = nc
    timeline.refresh()
    refreshUi()
    toast("Rendered. The original is no longer kept.")
}

/** Sets the project tempo. Clips marked Stretch with tempo changes are stretched to match. */
internal fun MainActivity.setBpm(v: Double) {
    val nb = v.coerceIn(30.0, 300.0)
    val old = project.bpm
    if (nb == old) return
    project.bpm = nb
    val locked = project.tracks.flatMap { t -> t.clips.filter { it.tempoLock }.map { t to it } }
    if (locked.isNotEmpty()) retempo(locked, old, nb)
    project.touch()
    refreshUi()
}

internal fun MainActivity.retempo(list: List<Pair<Track, Clip>>, old: Double, nb: Double) {
    val pct = (nb / old - 1.0) * 100.0
    showBusy("Fitting clips to the new tempo")
    Thread {
        val outs = ArrayList<Triple<Track, Clip, Pair<FloatArray, FloatArray?>>>()
        try {
            for ((t, c) in list) {
                val l = Dsp.glideStretch(Effects.region(c), pct, pct, 0.0, 0.0)
                var r = Effects.regionRight(c)?.let { Dsp.glideStretch(it, pct, pct, 0.0, 0.0) }
                val rr = r
                if (rr != null && rr.size != l.size) r = Dsp.resampleTo(rr, l.size)
                outs.add(Triple(t, c, l to r))
            }
        } catch (e: Throwable) {
        }
        runOnUiThread {
            hideBusy()
            if (outs.isEmpty()) return@runOnUiThread
            project.checkpoint("Follow tempo")
            for ((t, c, pr) in outs) {
                val i = t.clips.indexOf(c)
                if (i < 0) continue
                t.clips[i] = Clip(project.newId(), pr.first, c.name, c.start * old / nb, 0.0, pr.first.size.toDouble() / SR,
                    right = pr.second, color = c.color, pitch = c.pitch, speed = 100.0, tempoLock = true, group = c.group)
            }
            timeline.refresh()
            refreshUi()
        }
    }.start()
}

// ---- sample data ----


internal fun MainActivity.sampleExport() {
    val (a, b) = analyzeRange()
    if (b <= a) { toast("Nothing to export."); return }
    startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
        addCategory(Intent.CATEGORY_OPENABLE)
        type = "text/plain"
        putExtra(Intent.EXTRA_TITLE, projectName + " samples.txt")
    }, MainActivity.REQ_SAMPLE_EXPORT)
}

internal fun MainActivity.writeSamples(uri: Uri) {
    val (a, b) = analyzeRange()
    showBusy("Exporting samples")
    Thread {
        var ok = false
        try {
            contentResolver.openOutputStream(uri, "wt")?.bufferedWriter()?.use { w ->
                val buf = FloatArray(8192 * 2)
                var pos = (a * SR).toLong()
                val end = minOf((b * SR).toLong(), pos + 5_000_000L)
                while (pos < end) {
                    val n = minOf(8192L, end - pos).toInt()
                    java.util.Arrays.fill(buf, 0f)
                    mixInto(project, buf, pos)
                    for (i in 0 until n) w.write(String.format(java.util.Locale.US, "%.6f\n", (buf[i * 2] + buf[i * 2 + 1]) * 0.5f))
                    pos += n
                }
            }
            ok = true
        } catch (e: Throwable) {
        }
        runOnUiThread { hideBusy(); toast(if (ok) "Samples exported" else "Couldn’t export the samples.") }
    }.start()
}

internal fun MainActivity.sampleImport() {
    startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
        addCategory(Intent.CATEGORY_OPENABLE)
        type = "*/*"
    }, MainActivity.REQ_SAMPLE_IMPORT)
}

internal fun MainActivity.readSamples(uri: Uri) {
    showBusy("Reading samples")
    Thread {
        var out: FloatArray? = null
        try {
            val list = ArrayList<Float>()
            contentResolver.openInputStream(uri)?.bufferedReader()?.useLines { lines ->
                for (line in lines) for (tok in line.split(' ', ',', '\t', ';')) {
                    val f = tok.trim().toFloatOrNull() ?: continue
                    if (list.size < 20_000_000) list.add(f.coerceIn(-1f, 1f))
                }
            }
            if (list.isNotEmpty()) out = FloatArray(list.size) { list[it] }
        } catch (e: Throwable) {
        }
        runOnUiThread {
            hideBusy()
            val o = out
            if (o == null) toast("No numbers found in that file.") else addClip(o, "Sample data", timeline.head)
        }
    }.start()
}
