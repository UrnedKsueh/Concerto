package com.concerto.app

import android.app.Activity
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.view.ViewGroup
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Measures how long sound takes to leave the phone and come back in. It plays short clicks through the same path a recording
 * uses, listens for them, and works out the delay. That delay is what Latency compensation should be set to, as a negative number.
 */
object LatencyTest {
    /** True while measuring, so live monitoring keeps out of the way. */
    @Volatile var busy = false

    /** When each click is played, in seconds from the start. They are further apart than [SEARCH], so a click can never be mistaken for the next one. */
    val TIMES = doubleArrayOf(0.6, 1.3, 2.0, 2.7, 3.4)

    /** How far after a click to look for it, in seconds. Delays longer than this cannot be measured. */
    const val SEARCH = 0.5

    /** The result of a measurement. [ms] is the delay, [used] how many clicks were found, [spreadMs] how far apart the delays were. */
    class Result(val ms: Double, val used: Int, val spreadMs: Double)

    /** A sharp 4 ms burst of 2 kHz. It is easy to pick out of room noise and it has a clear position in time. */
    fun burst(rate: Int = SR): FloatArray {
        val n = rate * 4 / 1000
        return FloatArray(n) { i ->
            val w = 0.5 - 0.5 * Math.cos(2.0 * PI * i / (n - 1))
            (0.9 * w * sin(2.0 * PI * 2000.0 * i / rate)).toFloat()
        }
    }

    /**
     * Looks for each burst in [rec] and returns the middle delay, in ms, between the time it was played and the time it was heard.
     * It returns null when fewer than three bursts could be found clearly.
     */
    fun analyse(rec: FloatArray, rate: Int, times: DoubleArray, burst: FloatArray): Result? {
        // Running totals of the squared signal, so the loudness of any stretch can be read in one step.
        val pre = DoubleArray(rec.size + 1)
        for (i in rec.indices) pre[i + 1] = pre[i] + rec[i].toDouble() * rec[i]
        var be = 0.0
        for (v in burst) be += v.toDouble() * v
        val delays = ArrayList<Double>()
        for (t in times) {
            val start = (t * rate).toInt()
            val maxLag = (SEARCH * rate).toInt()
            var best = 0.0
            var bestLag = -1
            var sumScore = 0.0
            var n = 0
            for (lag in 0..maxLag) {
                val pos = start + lag
                if (pos + burst.size > rec.size) break
                var c = 0.0
                for (i in burst.indices) c += rec[pos + i].toDouble() * burst[i]
                val e = pre[pos + burst.size] - pre[pos]
                // How much the stretch looks like the burst, from 0 (not at all) to 1 (exactly), whatever its loudness.
                val score = if (e > 1e-12) c / sqrt(e * be) else 0.0
                sumScore += abs(score)
                n++
                if (score > best) {
                    best = score
                    bestLag = lag
                }
            }
            val avg = if (n > 0) sumScore / n else 0.0
            if (bestLag >= 0 && best > 0.45 && best > avg * 6.0) delays.add(bestLag * 1000.0 / rate)
        }
        if (delays.size < 3) return null
        delays.sort()
        val median = if (delays.size % 2 == 1) delays[delays.size / 2] else (delays[delays.size / 2 - 1] + delays[delays.size / 2]) / 2.0
        return Result(median, delays.size, delays.last() - delays.first())
    }

    /** The clip that is played: silence with a burst at each of [TIMES]. */
    fun playback(rate: Int = SR): FloatArray {
        val b = burst(rate)
        val out = FloatArray(((TIMES.last() + SEARCH + 0.2) * rate).toInt())
        for (t in TIMES) System.arraycopy(b, 0, out, (t * rate).toInt(), b.size)
        return out
    }

    /** Plays the clicks and records them, then analyses what came back. Blocks for about four seconds, so call it off the main thread. */
    fun measure(source: Int, firstChannel: Int, lowLatency: Boolean): Result? {
        busy = true
        try {
            // Gives live monitoring time to let go of the microphone.
            Thread.sleep(400)
            return measureNow(source, firstChannel, lowLatency)
        } finally {
            busy = false
        }
    }

    private fun measureNow(source: Int, firstChannel: Int, lowLatency: Boolean): Result? {
        val pcm = playback()
        val p = Project()
        val tr = Track(p.newId(), "Latency test", 0)
        tr.clips.add(Clip(p.newId(), pcm, "Clicks", 0.0, 0.0, pcm.size.toDouble() / SR))
        p.tracks.add(tr)
        val engine = Engine(p)
        engine.lowLatency = lowLatency
        val rec = Recorder()
        rec.source = source
        rec.firstChannel = firstChannel
        rec.stereo = false
        rec.gain = 1f
        rec.monitor = false
        // The same order as a real take: the microphone opens, then playback starts.
        if (!rec.start()) return null
        engine.play(0.0, true)
        try {
            Thread.sleep(((TIMES.last() + SEARCH + 0.3) * 1000).toLong())
        } catch (e: InterruptedException) {
        }
        engine.stop()
        val heard = rec.stop()
        return analyse(heard, SR, TIMES, burst())
    }
}

/** The Measure latency window. It explains the test, runs it, and offers to set Latency compensation to the result. */
fun showLatencyTest(act: Activity, prefs: Prefs, onApplied: () -> Unit) {
    val main = Handler(Looper.getMainLooper())
    if (act.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
        android.widget.Toast.makeText(act, "Allow microphone access first. Record once, then try again.", android.widget.Toast.LENGTH_LONG).show()
        return
    }
    dlgBuilder(act).setTitle("Measure latency")
        .setMessage(
            "Concerto plays five clicks and listens for them. Turn the phone volume up, take headphones off and keep the room quiet. " +
                "Or plug a cable from the headphone output to the input.\n\nThe result sets Latency compensation, so recordings line up with what you heard."
        )
        .setPositiveButton("Start") { _, _ ->
            val dc = dialogContext(act)
            val d = act.resources.displayMetrics.density
            val text = TextView(dc).apply {
                textSize = 14f
                text = "Listening..."
            }
            val bar = ProgressBar(dc, null, android.R.attr.progressBarStyleHorizontal).apply { isIndeterminate = true }
            val col = LinearLayout(dc).apply {
                orientation = LinearLayout.VERTICAL
                setPadding((22 * d).toInt(), (6 * d).toInt(), (22 * d).toInt(), (4 * d).toInt())
                addView(text, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
                addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = (12 * d).toInt() })
            }
            val wait = dlgBuilder(act).setTitle("Measuring").setView(col).setCancelable(false).create()
            wait.show()
            val source = MicInput.source(act, prefs.inputType)
            val first = if (AudioDevices.maxChannels(AudioDevices.inp) > 2) prefs.inChannel else 0
            val low = prefs.lowLatency != 0
            Thread {
                val r = try { LatencyTest.measure(source, first, low) } catch (e: Throwable) { null }
                main.post {
                    try { wait.dismiss() } catch (e: Exception) { }
                    if (act.isFinishing || act.isDestroyed) return@post
                    if (r == null) {
                        dlgBuilder(act).setTitle("Could not measure")
                            .setMessage(
                                "Concerto did not hear the clicks clearly. Turn the volume up, take headphones off, move to a quiet room and try again. " +
                                    "If the speaker and microphone are far apart, use a cable instead."
                            )
                            .setPositiveButton("OK", null).show()
                    } else {
                        val value = -r.ms.roundToInt()
                        val tidy = if (r.spreadMs > 12.0) "\n\nThe clicks did not all agree, so try again in a quieter room for a steadier result." else ""
                        dlgBuilder(act).setTitle("Latency measured")
                            .setMessage(
                                "Sound takes about " + r.ms.roundToInt() + " ms to go out and come back in. Heard " + r.used + " of " + LatencyTest.TIMES.size +
                                    " clicks.\n\nSet Latency compensation to " + value + " ms?" + tidy
                            )
                            .setPositiveButton("Set it") { _, _ ->
                                prefs.latencyMs = value
                                onApplied()
                            }
                            .setNegativeButton("Cancel", null)
                            .show()
                    }
                }
            }.start()
        }
        .setNegativeButton("Cancel", null)
        .show()
}
