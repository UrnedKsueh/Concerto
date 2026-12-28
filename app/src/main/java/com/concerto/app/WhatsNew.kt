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
            26, "1.6", "23 Dec 2026", listOf(
                "Cleaner recordings" to "Concerto can ask the phone for the raw microphone, with no automatic gain or noise reduction, and it now records in 32-bit float. Pick the Input type under Audio setup.",
                "Record at once" to "Recording starts the moment you tap record. If you want a countdown, set it under Preferences.",
                "Measure latency" to "Concerto plays clicks, listens for them and sets Latency compensation for you, so what you record lines up with what you hear.",
                "Lower delay" to "Playback asks Android for its fast path while you record, input monitoring reads the microphone in smaller pieces, and new installs start at your phone's own sample rate.",
                "Record with the screen off" to "A recording now carries on when the screen turns off or you switch apps. A notification shows while it does, and you can tap it to come back.",
                "Interface inputs" to "On a multichannel USB interface, pick which input to record from. Concerto also tells you when the microphone is a Bluetooth one, because they sound thin for music.",
                "Clip bar on phones" to "Select a clip and a bar of one-tap actions appears above the controls. It has Split, Cut, Copy, Paste, Duplicate and Delete, and More opens the full clip menu.",
                "Undo after delete" to "After you delete something, a message with an Undo button shows for a few seconds, so a slip costs one tap.",
                "Find effect" to "Search every effect by name. On a phone this is the way to reach all of them. The effects you used lately are listed first.",
                "Export remembers" to "The Export window comes back with the format, sample rate and switches you used last time.",
                "New effect windows" to "Every effect in the Effect menu now has knobs like the live effects, and many show a picture that moves as you turn them, like the level by frequency for EQ or the curve of a compressor. There is a Reset button too.",
                "Menus that fit" to "The track and clip menus slide up to fit the screen and scroll when they are long.",
                "Hear your effects" to "With headphones in, input monitoring now plays the selected track's live effects. The take is still recorded dry.",
                "More effect graphs" to "Eleven more effects have a graph or picture beside their settings.",
                "Drag the slider" to "In Amplify, Match loudness, Change pitch and Deep stretch, drag the slider under the big number.",
                "Volume in Studio" to "The Studio workspace now has the same volume and level strip on the right as Simple.",
                "Faster processing" to "The spectrogram and Reverb now run in native code.",
                "Fixes and icons" to "A crash on launch is fixed, the three dots on a clip open its menu, and more menu items have icons."
            )
        ),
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
