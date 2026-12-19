package com.concerto.app

import android.app.Activity
import android.content.Context
import android.os.Build
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** One release in the What's new list. [items] are a short heading and a sentence under it. */
class ReleaseNote(val code: Int, val name: String, val date: String, val items: List<Pair<String, String>>)

/**
 * The What's new text, kept inside the app so it works without the internet. Add the newest release at the top and
 * give it the same code as `versionCode` in app/build.gradle.
 */
object WhatsNew {
    val RELEASES = listOf(
        ReleaseNote(
            25, "1.5", "18 Dec 2026", listOf(
                "Projects page on phones" to "Concerto now opens on your projects, so it no longer jumps straight into recording. Press Back in the editor to return to it.",
                "Four new live effects" to "Equalizer, Filter, Noise Gate and Delay can be added to any track or to the master.",
                "A visual Equalizer" to "The Equalizer now has a graph with a dot for each band. Drag a dot to move its frequency and gain, double tap it to reset, and watch the sound behind the curve.",
                "Analyzer" to "A new live effect that shows the spectrum and the waveform of a track or the master, with smoothing, a peak line, a freeze switch and a log or linear scale.",
                "A better Export window" to "Export one mix, each track as its own file, or just the selection. Choose the sample rate, normalize the level and turn dither on or off. A progress bar lets you cancel, and you can share or open the result when it finishes.",
                "Effects button on phone tracks" to "Open a track's effects with one tap, right beside its name.",
                "Smoother frequency knobs" to "Knobs that set a frequency now move evenly from low to high.",
                "Help on phones" to "The menu now has a Help section with What's new, the tour, update check and About."
            )
        ),
        ReleaseNote(
            24, "1.4", "13 Dec 2026", listOf(
                "First public release" to "A multitrack editor with 30+ effects, live effect chains, generators, a Step Sequencer and Piano Roll, plugins, spectrogram tools and WAV export. No ads, no account and no internet permission."
            )
        )
    )

    /**
     * The releases to show someone who last saw [seen]. A new install or an unknown version gets the newest release
     * only, and nobody is shown more than three at once.
     */
    fun since(seen: Int): List<ReleaseNote> {
        val newer = RELEASES.filter { it.code > seen }
        return if (seen <= 0 || newer.isEmpty()) listOf(RELEASES.first()) else newer.take(3)
    }
}

/** The version code of the installed app, or 0 if it cannot be read. */
fun appVersionCode(ctx: Context): Int = try {
    val pi = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
    if (Build.VERSION.SDK_INT >= 28) pi.longVersionCode.toInt() else @Suppress("DEPRECATION") pi.versionCode
} catch (e: Exception) {
    0
}

/** Shows [notes] in a window. [onAll] opens the full list of releases, and [onClosed] runs when the window goes away. */
fun showWhatsNew(act: Activity, notes: List<ReleaseNote>, onAll: () -> Unit, onClosed: () -> Unit = {}) {
    val dc = dialogContext(act)
    val d = act.resources.displayMetrics.density
    fun dp(v: Int) = (v * d).toInt()
    val col = LinearLayout(dc).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(22), dp(4), dp(22), dp(4))
    }
    for ((n, note) in notes.withIndex()) {
        if (notes.size > 1) {
            col.addView(TextView(dc).apply {
                text = "Concerto " + note.name + "  " + note.date
                textSize = 14f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                setTextColor(C.ACC)
                setPadding(0, if (n == 0) 0 else dp(16), 0, dp(2))
            })
        }
        for ((title, body) in note.items) {
            col.addView(TextView(dc).apply {
                text = title
                textSize = 15f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                setTextColor(C.TEXT)
                setPadding(0, dp(10), 0, 0)
            })
            col.addView(TextView(dc).apply {
                text = body
                textSize = 13.5f
                setTextColor(C.DIM)
                setPadding(0, dp(2), 0, 0)
            })
        }
    }
    val title = if (notes.size == 1) "What's new in " + notes[0].name else "What's new"
    val scroll = ScrollView(dc).apply { addView(col, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT) }
    dlgBuilder(act).setTitle(title)
        .setView(scroll)
        .setPositiveButton("Got it", null)
        .setNeutralButton("All releases") { _, _ -> onAll() }
        .setOnDismissListener { onClosed() }
        .show()
}
