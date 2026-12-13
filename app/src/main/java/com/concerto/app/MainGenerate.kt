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

// Generate, Analyze and Help menus: what each entry does. These are extension functions of MainActivity, moved out of MainActivity.kt to keep that file smaller.

// ---- Generate menu ----


internal fun MainActivity.gNum(s: String, def: Double, lo: Double, hi: Double): Double = (s.toDoubleOrNull() ?: def).coerceIn(lo, hi)

internal fun MainActivity.genAt(d: FloatArray, name: String) {
    if (d.isEmpty()) { toast("Nothing to generate."); return }
    addClip(d, name, timeline.head)
}

internal fun MainActivity.genDlg(def: GenDef, over: Map<String, Double> = emptyMap()) {
    showGenDialog(this, def, over) { pcm, name -> genAt(pcm, name) }
}

internal fun MainActivity.genSweep() = genDlg(GenDefs.SWEEP)

internal fun MainActivity.genKeypad() = genDlg(GenDefs.KEYPAD)

internal fun MainActivity.genNoise() = genDlg(GenDefs.NOISE)

internal fun MainActivity.genSilence() = genDlg(GenDefs.SILENCE)

internal fun MainActivity.genTone() = genDlg(GenDefs.TONE)

internal fun MainActivity.genPluck() = genDlg(GenDefs.PLUCK)

internal fun MainActivity.genClicks() = genDlg(GenDefs.CLICKS, mapOf("bpm" to project.bpm.coerceIn(30.0, 300.0), "beats" to project.beatsPerBar.toDouble().coerceIn(1.0, 20.0)))

internal fun MainActivity.genLayered() = genDlg(GenDefs.LAYERED)

internal fun MainActivity.generateDial(): List<DialItem>? {
    if (timeline.panOnly) {
        toast("Turn off pan only to edit.")
        return null
    }
    val own = PluginHost.list(this).filter { !it.isEffect && it.builtin }.map { pl ->
        DialItem(pl.label, autoIcon(pl.label).takeIf { it != 0 } ?: R.drawable.ic_plug, action = { openPlugin(pl) })
    }
    return own + listOf(
        DialItem("Sweep", R.drawable.ic_sweep, action = { genSweep() }),
        DialItem("Keypad tones", R.drawable.ic_keypad, action = { genKeypad() }),
        DialItem("Noise", R.drawable.ic_noise, action = { genNoise() }),
        DialItem("Silence", R.drawable.ic_silence, action = { genSilence() }),
        DialItem("Tone", R.drawable.ic_wave, action = { genTone() }),
        DialItem("Plucked string", R.drawable.ic_pluck, action = { genPluck() }),
        DialItem("Click pattern", R.drawable.ic_grid, action = { genClicks() }),
        DialItem("Layered drum", R.drawable.ic_drum, action = { genLayered() })
    )
}

// ---- Analyze menu ----


internal fun MainActivity.analyzeRange(): Pair<Double, Double> =
    if (timeline.hasRange) timeline.selStart to timeline.selEnd else 0.0 to project.end()

internal fun MainActivity.measureRms() {
    val (a, b) = analyzeRange()
    if (b <= a) { toast("Nothing to measure."); return }
    showBusy("Measuring")
    Thread {
        val r = Analyze.levels(project, a, b)
        runOnUiThread {
            hideBusy()
            val msg = "Range: " + fmt(a) + " to " + fmt(b) + " (" + String.format(java.util.Locale.US, "%.2f", r.seconds) + " s)\n\n" +
                "RMS left: " + Analyze.db(r.rmsL) + "\nRMS right: " + Analyze.db(r.rmsR) + "\n" +
                "Peak left: " + Analyze.db(r.peakL) + "\nPeak right: " + Analyze.db(r.peakR)
            dlgBuilder(this).setTitle("Measure RMS").setMessage(msg).setPositiveButton("OK", null).show()
        }
    }.start()
}

internal fun MainActivity.beatFinder() {
    val (a, b) = analyzeRange()
    if (b - a < 4.0) { toast("Select at least 4 seconds of audio."); return }
    showBusy("Finding the beat")
    Thread {
        val t = Analyze.tempo(Analyze.envelope(project, a, b), a)
        runOnUiThread {
            hideBusy()
            if (t == null) { toast("No steady beat found."); return@runOnUiThread }
            val bpm = Math.round(t.bpm * 10.0) / 10.0
            dlgBuilder(this).setTitle("Tempo estimate")
                .setMessage("Estimated tempo: " + fmtBpm(bpm) + " BPM\nFirst beat near " + fmt(t.firstBeat) + "\n\nSet the project tempo to this?")
                .setPositiveButton("Set tempo") { _, _ -> setBpm(bpm) }
                .setNegativeButton("Close", null).show()
        }
    }.start()
}

// ---- Help menu ----


internal fun MainActivity.openUrl(url: String) {
    try {
        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    } catch (e: Exception) {
        toast("No app can open this link.")
    }
}

internal fun MainActivity.checkForUpdate() {
    val v = try { packageManager.getPackageInfo(packageName, 0).versionName } catch (e: Exception) { null }
    toast("You have Concerto " + (v ?: "") + ". Opening the releases page.")
    openUrl("https://github.com/UrnedKsueh/Concerto/releases/latest")
}

internal fun MainActivity.revertFactory() {
    dlgBuilder(this).setTitle("Revert to factory settings")
        .setMessage("All Preferences go back to their defaults. Your projects and presets are not touched.")
        .setPositiveButton("Revert") { _, _ ->
            prefs.reset()
            applyPrefs()
            toast("Settings reset.")
        }
        .setNegativeButton("Cancel", null).show()
}
