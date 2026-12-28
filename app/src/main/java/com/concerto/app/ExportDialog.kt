package com.concerto.app

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Paint
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView

/** What the person picked in the export dialog. */
class ExportChoice(
    val mode: Int,
    val bits: Int,
    val includeMuted: Boolean,
    val rate: Int = SR,
    val normalize: Boolean = false,
    val dither: Boolean = false
) {
    companion object {
        val RATES = intArrayOf(44100, 48000)
        const val MIX = 0
        const val STEMS = 1
        const val SELECTION = 2
    }
}

/** A round radio mark that is always easy to see, filled when chosen. */
private class ExportRadio(ctx: Context) : View(ctx) {
    var on = false
        set(v) {
            field = v
            invalidate()
        }
    var live = true
        set(v) {
            field = v
            invalidate()
        }
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val d = resources.displayMetrics.density

    override fun onMeasure(w: Int, h: Int) {
        val s = (22 * d).toInt()
        setMeasuredDimension(s, s)
    }

    override fun onDraw(c: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val r = width / 2f - 2f * d
        p.style = Paint.Style.STROKE
        p.strokeWidth = 2f * d
        p.color = if (on) C.ACC else C.DIM
        p.alpha = if (live) 255 else 110
        c.drawCircle(cx, cy, r, p)
        if (on) {
            p.style = Paint.Style.FILL
            p.color = C.ACC
            p.alpha = if (live) 255 else 110
            c.drawCircle(cx, cy, r - 5f * d, p)
        }
    }
}

/**
 * The export window. It asks what to export (one mixed file, one file per track, or the selection) and the bit
 * depth. The bit depth starts on [defaultBits] and the choice made is always drawn filled, so it is clear what is picked.
 * [stems] is the number of tracks that have sound, and [hasRange] is true while a range is selected on the timeline.
 */
fun showExportDialog(
    act: Activity, hasRange: Boolean, defaultBits: Int, stems: Int,
    defaultRate: Int = SR, defaultDither: Boolean = false,
    defaultNormalize: Boolean = false, defaultMuted: Boolean = false, onGo: (ExportChoice) -> Unit
) {
    val dc = dialogContext(act)
    val d = act.resources.displayMetrics.density
    fun dp(v: Int) = (v * d).toInt()

    var mode = ExportChoice.MIX
    var bits = defaultBits.coerceIn(0, 2)
    val modeDots = ArrayList<ExportRadio>()
    val bitDots = ArrayList<ExportRadio>()
    val rateDots = ArrayList<ExportRadio>()
    var rateIdx = ExportChoice.RATES.indexOf(defaultRate).let { if (it >= 0) it else 0 }
    lateinit var mutedBox: CheckBox
    lateinit var normBox: CheckBox
    lateinit var ditherBox: CheckBox

    fun heading(text: String) = TextView(dc).apply {
        this.text = text
        textSize = 13f
        setTypeface(typeface, android.graphics.Typeface.BOLD)
        setPadding(0, dp(10), 0, dp(2))
    }

    /** One tappable row, with the radio mark on the left and a short note under the label. */
    fun row(label: String, note: String, enabled: Boolean, dots: ArrayList<ExportRadio>, onTap: (Int) -> Unit): View {
        val index = dots.size
        val dot = ExportRadio(dc).apply { live = enabled }
        dots.add(dot)
        val texts = LinearLayout(dc).apply { orientation = LinearLayout.VERTICAL }
        texts.addView(TextView(dc).apply {
            text = label
            textSize = 15f
            alpha = if (enabled) 1f else 0.5f
        })
        texts.addView(TextView(dc).apply {
            text = note
            textSize = 12f
            setTextColor(C.DIM)
        })
        return LinearLayout(dc).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(7), 0, dp(7))
            addView(dot, LinearLayout.LayoutParams(dp(22), dp(22)))
            addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(14) })
            if (enabled) setOnClickListener { onTap(index) }
        }
    }

    fun refresh() {
        for ((i, dot) in modeDots.withIndex()) dot.on = i == mode
        for ((i, dot) in bitDots.withIndex()) dot.on = i == bits
        for ((i, dot) in rateDots.withIndex()) dot.on = i == rateIdx
        mutedBox.visibility = if (mode == ExportChoice.STEMS) View.VISIBLE else View.GONE
        // Dither only matters when the file has 16 bits.
        ditherBox.visibility = if (bits == 0) View.VISIBLE else View.GONE
    }

    val col = LinearLayout(dc).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(22), dp(4), dp(22), dp(0))
    }
    col.addView(heading("What to export"))
    col.addView(row("Mix down to one file", "Everything, with the master effects", true, modeDots) { mode = ExportChoice.MIX; refresh() })
    col.addView(
        row(
            "Each track as its own file",
            if (stems > 0) "One WAV per track in a folder you pick. Track effects, volume and pan are included, master effects are not."
            else "There are no tracks with sound yet.",
            stems > 0, modeDots
        ) { mode = ExportChoice.STEMS; refresh() }
    )
    col.addView(
        row(
            "Selection only",
            if (hasRange) "Only the range selected on the timeline" else "Select a range on the timeline first",
            hasRange, modeDots
        ) { mode = ExportChoice.SELECTION; refresh() }
    )
    mutedBox = CheckBox(dc).apply {
        text = "Include muted tracks"
        textSize = 14f
        isChecked = defaultMuted
        visibility = View.GONE
    }
    col.addView(mutedBox, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(34) })

    col.addView(heading("Format"))
    col.addView(row("16-bit PCM", "Smallest files, plays everywhere", true, bitDots) { bits = 0; refresh() })
    col.addView(row("24-bit PCM", "More headroom for further editing", true, bitDots) { bits = 1; refresh() })
    col.addView(row("32-bit float", "Highest precision, biggest files", true, bitDots) { bits = 2; refresh() })

    col.addView(heading("Sample rate"))
    for ((i, hz) in ExportChoice.RATES.withIndex()) {
        val label = if (hz == 44100) "44.1 kHz" else "48 kHz"
        val note = if (hz == SR) "Same as the project, no conversion"
        else if (hz == 44100) "CD quality. The audio is converted."
        else "Video and most phones. The audio is converted."
        col.addView(row(label, note, true, rateDots) { rateIdx = i; refresh() })
    }

    col.addView(heading("Finishing"))
    normBox = CheckBox(dc).apply {
        text = "Normalize (loudest peak to -1 dB)"
        textSize = 14f
        isChecked = defaultNormalize
    }
    ditherBox = CheckBox(dc).apply {
        text = "Dither (smoother 16-bit files)"
        textSize = 14f
        isChecked = defaultDither
    }
    col.addView(normBox, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    col.addView(ditherBox, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    refresh()

    val scroll = ScrollView(dc).apply { addView(col) }
    dlgBuilder(act).setTitle("Export WAV")
        .setView(scroll)
        .setPositiveButton("Export") { _, _ ->
            onGo(ExportChoice(mode, bits, mutedBox.isChecked, ExportChoice.RATES[rateIdx], normBox.isChecked, bits == 0 && ditherBox.isChecked))
        }
        .setNegativeButton("Cancel", null)
        .show()
}

/** The progress window shown while a file is being written. */
class ExportProgress(private val dialog: AlertDialog, private val text: TextView, private val bar: ProgressBar) {
    /** Shows [message] and fills the bar to [fraction], from 0 to 1. Call it on the main thread. */
    fun set(message: String, fraction: Double) {
        text.text = message
        bar.progress = (fraction * 1000).toInt().coerceIn(0, 1000)
    }

    /** Shows that the export is stopping, and stops the Cancel button from being pressed twice. */
    fun cancelling() {
        text.text = "Stopping..."
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE)?.isEnabled = false
    }

    val window: AlertDialog get() = dialog
}

/** A window with a progress bar and a Cancel button. [onCancel] runs when Cancel is pressed, and the window stays until you dismiss it. */
fun showExportProgress(act: Activity, title: String, onCancel: () -> Unit): ExportProgress {
    val dc = dialogContext(act)
    val d = act.resources.displayMetrics.density
    val text = TextView(dc).apply {
        textSize = 14f
        this.text = "Starting..."
    }
    val bar = ProgressBar(dc, null, android.R.attr.progressBarStyleHorizontal).apply {
        max = 1000
        isIndeterminate = false
        progressTintList = ColorStateList.valueOf(C.ACC)
        progressBackgroundTintList = ColorStateList.valueOf(C.LINE)
    }
    val col = LinearLayout(dc).apply {
        orientation = LinearLayout.VERTICAL
        setPadding((22 * d).toInt(), (6 * d).toInt(), (22 * d).toInt(), (4 * d).toInt())
        addView(text, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = (12 * d).toInt() })
    }
    val dialog = dlgBuilder(act).setTitle(title).setView(col).setCancelable(false).setNegativeButton("Cancel", null).create()
    dialog.show()
    val progress = ExportProgress(dialog, text, bar)
    // Setting the listener after show() keeps the window open when Cancel is pressed.
    dialog.getButton(AlertDialog.BUTTON_NEGATIVE)?.setOnClickListener {
        progress.cancelling()
        onCancel()
    }
    return progress
}

/** What to do with the files once an export has finished. Each action is left out when its callback is null. */
fun showExportDone(act: Activity, message: String, onShare: (() -> Unit)?, openLabel: String, onOpen: (() -> Unit)?) {
    val b = dlgBuilder(act).setTitle("Export finished").setMessage(message).setNegativeButton("Done", null)
    if (onShare != null) b.setPositiveButton("Share") { _, _ -> onShare() }
    if (onOpen != null) b.setNeutralButton(openLabel) { _, _ -> onOpen() }
    b.show()
}
