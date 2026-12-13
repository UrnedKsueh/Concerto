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

// Labels, groups, metadata and history. These are extension functions of MainActivity, moved out of MainActivity.kt to keep that file smaller.

// ---- labels ----


internal fun MainActivity.fmt3(x: Double) = String.format(java.util.Locale.US, "%.3f", x)

internal fun MainActivity.trimNum(x: Double) = if (x % 1.0 == 0.0) x.toInt().toString() else String.format(java.util.Locale.US, "%.2f", x)

internal fun MainActivity.labelTrackFor(): Track {
    val sel = timeline.selTrack
    if (sel != null && sel.isLabel && sel in project.tracks) return sel
    project.tracks.firstOrNull { it.isLabel }?.let { return it }
    return project.addLabelTrack()
}

internal fun MainActivity.addLabelTrack() {
    if (timeline.panOnly) { toast("Turn off pan only to edit."); return }
    project.checkpoint("Add label track")
    timeline.selTrack = project.addLabelTrack()
    timeline.refresh()
    refreshUi()
}

internal fun MainActivity.putLabel(start: Double, end: Double, text: String) {
    project.checkpoint("Add label")
    val t = labelTrackFor()
    t.labels.add(LabelItem(project.newId(), start, end, text))
    timeline.selTrack = t
    timeline.refresh()
    refreshUi()
}

internal fun MainActivity.allLabels(): List<Pair<Track, LabelItem>> =
    project.tracks.filter { it.isLabel }.flatMap { t -> t.labels.map { t to it } }.sortedBy { it.second.start }

internal fun MainActivity.addLabelDialog() {
    val a = if (timeline.hasRange) timeline.selStart else timeline.head
    val b = if (timeline.hasRange) timeline.selEnd else a
    val n = allLabels().size + 1
    paramDialog(this, "Add label", listOf(DField("Text", "Label " + n)), "Add") { v ->
        putLabel(a, b, v[0].ifEmpty { "Label " + n })
    }
}

internal fun MainActivity.editLabel(t: Track, lb: LabelItem) {
    paramDialog(this, "Edit label", listOf(
        DField("Text", lb.text), DField("Start (seconds)", fmt3(lb.start)), DField("End (seconds)", fmt3(lb.end))
    ), "OK") { v ->
        val st = gNum(v[1], lb.start, 0.0, 1e7)
        val en = gNum(v[2], lb.end, st, 1e7)
        val i = t.labels.indexOf(lb)
        if (i >= 0) {
            project.checkpoint("Edit label")
            t.labels[i] = LabelItem(lb.id, st, en, v[0])
            timeline.refresh()
            refreshUi()
        }
    }
}

internal fun MainActivity.renameLabelCmd() {
    val all = allLabels()
    val hits = if (timeline.hasRange) all.filter { it.second.end >= timeline.selStart && it.second.start <= timeline.selEnd }
    else all.filter { timeline.head >= it.second.start - 0.05 && timeline.head <= it.second.end + 0.05 }
    when {
        hits.isEmpty() -> toast("Move the playhead onto a label, or select over one.")
        hits.size == 1 -> editLabel(hits[0].first, hits[0].second)
        else -> manageLabels(hits)
    }
}

internal fun MainActivity.manageLabels(list: List<Pair<Track, LabelItem>> = allLabels()) {
    if (list.isEmpty()) { toast("No labels yet. Use Edit, Label, Add label."); return }
    val names = list.map { (it.second.text.ifEmpty { "(no text)" }) + "   " + fmt(it.second.start) }.toTypedArray()
    dlgBuilder(this).setTitle("Labels").setItems(names) { _, i ->
        val (t, lb) = list[i]
        dlgBuilder(this).setTitle(lb.text.ifEmpty { "Label" }).setItems(arrayOf("Edit", "Go to", "Select its region", "Delete")) { _, k ->
            when (k) {
                0 -> editLabel(t, lb)
                1 -> { timeline.head = lb.start; timeline.revealHead(); refreshUi() }
                2 -> { if (lb.end > lb.start + 0.001) timeline.setRange(lb.start, lb.end, null) else toast("This label is a point."); refreshUi() }
                else -> { project.checkpoint("Delete label"); t.labels.remove(lb); timeline.refresh(); refreshUi() }
            }
        }.show()
    }.setNegativeButton("Close", null).show()
}

internal fun MainActivity.exportLabels() {
    if (allLabels().isEmpty()) { toast("There are no labels to export."); return }
    startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
        addCategory(Intent.CATEGORY_OPENABLE)
        type = "text/plain"
        putExtra(Intent.EXTRA_TITLE, projectName + " labels.txt")
    }, MainActivity.REQ_EXPORT_LABELS)
}

internal fun MainActivity.writeLabels(uri: Uri) {
    try {
        val sb = StringBuilder()
        for ((_, l) in allLabels()) sb.append(String.format(java.util.Locale.US, "%.6f\t%.6f\t%s\n", l.start, l.end, l.text.replace('\n', ' ')))
        contentResolver.openOutputStream(uri, "wt")?.use { it.write(sb.toString().toByteArray(Charsets.UTF_8)) }
        toast("Labels exported")
    } catch (e: Throwable) {
        toast("Couldn’t export the labels.")
    }
}

internal fun MainActivity.labelSounds() {
    val (a, b) = analyzeRange()
    if (b - a < 0.2) { toast("Nothing to label."); return }
    paramDialog(this, "Mark sounds", listOf(
        DField("Threshold (dB)", "-40"), DField("Minimum sound length (s)", "0.2"),
        DField("Minimum gap between sounds (s)", "0.5"), DField("Label text", "Sound")
    ), "Label") { v ->
        val lim = Math.pow(10.0, gNum(v[0], -40.0, -100.0, 0.0) / 20.0)
        val minSnd = gNum(v[1], 0.2, 0.01, 60.0)
        val minSil = gNum(v[2], 0.5, 0.01, 60.0)
        val base = v[3].ifEmpty { "Sound" }
        showBusy("Finding sounds")
        Thread {
            val env = Analyze.envelope(project, a, b)
            val hop = Analyze.HOP.toDouble() / SR
            val regs = ArrayList<DoubleArray>()
            var st = -1
            var last = -1
            for (i in env.indices) {
                if (env[i] >= lim) {
                    if (st < 0) st = i
                    last = i
                } else if (st >= 0 && (i - last) * hop >= minSil) {
                    regs.add(doubleArrayOf(a + st * hop, a + (last + 1) * hop))
                    st = -1
                }
            }
            if (st >= 0) regs.add(doubleArrayOf(a + st * hop, a + (last + 1) * hop))
            val good = regs.filter { it[1] - it[0] >= minSnd }
            runOnUiThread {
                hideBusy()
                if (good.isEmpty()) { toast("No sounds found."); return@runOnUiThread }
                project.checkpoint("Mark sounds")
                val t = labelTrackFor()
                good.forEachIndexed { k, r -> t.labels.add(LabelItem(project.newId(), r[0], r[1], base + " " + (k + 1))) }
                timeline.selTrack = t
                timeline.refresh()
                refreshUi()
                toast(good.size.toString() + " labels added.")
            }
        }.start()
    }
}

internal fun MainActivity.regularLabels() {
    val (a, b) = analyzeRange()
    if (b <= a) { toast("Nothing to label."); return }
    paramDialog(this, "Regular interval labels", listOf(
        DField("Interval (seconds)", "1"), DField("Label text", "Label"),
        DField("Kind", "Regions", listOf("Regions", "Points"))
    ), "Add") { v ->
        val step = gNum(v[0], 1.0, 0.01, 3600.0)
        val n = Math.ceil((b - a) / step).toInt()
        if (n > 5000) { toast("That would make over 5000 labels. Use a longer interval."); return@paramDialog }
        project.checkpoint("Regular interval labels")
        val t = labelTrackFor()
        for (k in 0 until n) {
            val s0 = a + k * step
            val e0 = if (v[2] == "Points") s0 else minOf(b, s0 + step)
            t.labels.add(LabelItem(project.newId(), s0, e0, v[1].ifEmpty { "Label" } + " " + (k + 1)))
        }
        timeline.selTrack = t
        timeline.refresh()
        refreshUi()
    }
}

// ---- groups ----


internal fun MainActivity.clipsInRange(): List<Clip> {
    val a = timeline.selStart
    val b = timeline.selEnd
    return timeline.rangeTracks().flatMap { it.clips.filter { c -> c.start < b && c.start + c.dur > a } }
}

internal fun MainActivity.groupClips() {
    val list = if (timeline.hasRange) clipsInRange() else emptyList()
    if (list.size < 2) { toast("Select a range that covers two or more clips."); return }
    project.checkpoint("Group clips")
    val g = project.newId()
    for (c in list) c.group = g
    project.touch()
    timeline.refresh()
    toast("Grouped " + list.size + " clips. They move together now.")
}

internal fun MainActivity.ungroupClips() {
    val ids = HashSet<Int>()
    timeline.selClip?.let { if (it.group != 0) ids.add(it.group) }
    if (timeline.hasRange) for (c in clipsInRange()) if (c.group != 0) ids.add(c.group)
    if (ids.isEmpty()) { toast("Select a grouped clip first."); return }
    project.checkpoint("Ungroup clips")
    for (t in project.tracks) for (c in t.clips) if (c.group in ids) c.group = 0
    project.touch()
    timeline.refresh()
    toast("Ungrouped")
}

// ---- metadata and history ----


internal fun MainActivity.trackTagsEditor() {
    showMetadataEditor(this, project) {
        project.touch()
        refreshUi()
    }
}

internal fun MainActivity.showHistory() {
    val total = project.undoCount + project.redoCount
    if (total == 0) { toast("No edits yet."); return }
    val dc = dialogContext(this)
    val label = TextView(dc).apply { textSize = 14f; setPadding(dp(20), dp(12), dp(20), dp(4)) }
    val bar = SeekBar(dc).apply { max = total; progress = project.undoCount; setPadding(dp(24), dp(8), dp(24), dp(8)) }
    val names = project.historyLabels()
    fun upd(p: Int) { label.text = "Step " + p + " of " + total + (if (p == 0) " (before any edit)" else ": " + names.getOrElse(p - 1) { "Edit" }) }
    upd(bar.progress)
    bar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
        override fun onProgressChanged(sb: SeekBar, value: Int, fromUser: Boolean) { upd(value) }
        override fun onStartTrackingTouch(sb: SeekBar) {}
        override fun onStopTrackingTouch(sb: SeekBar) {}
    })
    val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; addView(label); addView(bar) }
    dlgBuilder(this).setTitle("History").setView(col)
        .setPositiveButton("Go to step") { _, _ ->
            var diff = bar.progress - project.undoCount
            while (diff < 0 && project.canUndo) { project.undo(); diff++ }
            while (diff > 0 && project.canRedo) { project.redo(); diff-- }
            afterHistory()
        }
        .setNegativeButton("Cancel", null).show()
}
