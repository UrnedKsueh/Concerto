package com.concerto.app

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import android.os.SystemClock
import android.view.FrameMetrics
import android.view.View
import android.view.ViewTreeObserver
import android.view.Window
import java.util.Locale

/**
 * A small built-in measuring tool, opened from Help > Performance report. It records how long the app took to
 * show its first screen, how long each frame took to draw while a project plays, how much of each audio block's
 * time the mixer used, and how many times the audio output ran dry. It does nothing until the person starts it.
 */
object Perf {
    @Volatile var measuring = false
        private set
    private var firstFrameMs = -1L
    private var createMs = -1L
    private val lock = Any()
    private val frames = LongArray(6000)
    private var nFrames = 0
    // Where the time of a frame goes, summed over all frames: layout, recording the drawing on the app's thread,
    // handing it to the render thread, issuing the commands and waiting to swap the buffer.
    private val phase = LongArray(6)
    private var phaseFrames = 0L
    @Volatile private var mixBlocks = 0L
    @Volatile private var mixTotal = 0L
    @Volatile private var mixMax = 0L
    private var underrunBase = 0
    private var thread: HandlerThread? = null
    private var listener: Window.OnFrameMetricsAvailableListener? = null
    var lastReport: String? = null
        private set

    /** Called first thing in onCreate: how long the process had already been running. */
    fun onCreateStart() {
        if (createMs < 0) createMs = SystemClock.elapsedRealtime() - Process.getStartElapsedRealtime()
    }

    /** Notes the time of the first drawn frame, measured from the start of the process. */
    fun watchFirstFrame(v: View) {
        if (firstFrameMs >= 0) return
        v.viewTreeObserver.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                v.viewTreeObserver.removeOnPreDrawListener(this)
                if (firstFrameMs < 0) firstFrameMs = SystemClock.elapsedRealtime() - Process.getStartElapsedRealtime()
                return true
            }
        })
    }

    /** Called by the mixer for every audio block while measuring. */
    fun mix(ns: Long) {
        mixBlocks++
        mixTotal += ns
        if (ns > mixMax) mixMax = ns
    }

    fun start(act: Activity, engine: Engine) {
        if (measuring) return
        synchronized(lock) { nFrames = 0; phase.fill(0L); phaseFrames = 0L }
        mixBlocks = 0L
        mixTotal = 0L
        mixMax = 0L
        underrunBase = engine.underruns()
        val t = HandlerThread("concerto-perf")
        t.start()
        thread = t
        val l = Window.OnFrameMetricsAvailableListener { _, fm, _ ->
            val d = fm.getMetric(FrameMetrics.TOTAL_DURATION)
            synchronized(lock) {
                if (nFrames < frames.size) frames[nFrames++] = d
                phase[0] += fm.getMetric(FrameMetrics.LAYOUT_MEASURE_DURATION)
                phase[1] += fm.getMetric(FrameMetrics.DRAW_DURATION)
                phase[2] += fm.getMetric(FrameMetrics.SYNC_DURATION)
                phase[3] += fm.getMetric(FrameMetrics.COMMAND_ISSUE_DURATION)
                phase[4] += fm.getMetric(FrameMetrics.SWAP_BUFFERS_DURATION)
                phase[5] += fm.getMetric(FrameMetrics.INPUT_HANDLING_DURATION) + fm.getMetric(FrameMetrics.ANIMATION_DURATION)
                phaseFrames++
            }
        }
        listener = l
        act.window.addOnFrameMetricsAvailableListener(l, Handler(t.looper))
        measuring = true
    }

    private fun detach(act: Activity) {
        measuring = false
        listener?.let { try { act.window.removeOnFrameMetricsAvailableListener(it) } catch (e: Exception) { } }
        listener = null
        thread?.quitSafely()
        thread = null
    }

    /** Stops measuring without a report, for when the screen is closing. */
    fun cancel(act: Activity) {
        if (measuring) detach(act)
    }

    fun startupText(): String {
        val sb = StringBuilder()
        if (firstFrameMs >= 0) {
            val warm = createMs > 5000
            sb.append("Start: first screen drawn ").append(firstFrameMs).append(" ms after the process started")
            if (warm) sb.append(" (the app was already in memory, so this is not a cold start)")
            sb.append(".\n")
        }
        return sb.toString()
    }

    fun stop(act: Activity, engine: Engine, hz: Float): String {
        if (!measuring) return lastReport ?: "Nothing measured yet."
        detach(act)
        val f = synchronized(lock) { frames.copyOf(nFrames) }
        f.sort()
        fun ms(ns: Long) = String.format(Locale.US, "%.1f", ns / 1e6)
        val sb = StringBuilder()
        sb.append("Device: ").append(Build.MANUFACTURER).append(' ').append(Build.MODEL)
            .append(", Android ").append(Build.VERSION.RELEASE).append(" (API ").append(Build.VERSION.SDK_INT).append(")\n")
        sb.append("Screen ").append(hz.toInt()).append(" Hz, audio ").append(SR).append(" Hz, buffer ").append(BUFFER_MS).append(" ms\n\n")
        sb.append(startupText()).append('\n')
        if (f.isEmpty()) {
            sb.append("Drawing: no frames were drawn while measuring.\n")
        } else {
            val budget = 1e9 / hz
            val slow = f.count { it > budget * 1.5 }
            val avg = f.sum() / f.size
            fun pct(p: Double) = f[minOf(f.size - 1, (f.size * p).toInt())]
            sb.append("Drawing: ").append(f.size).append(" frames\n")
            sb.append("  average ").append(ms(avg)).append(" ms (a frame has ").append(ms(budget.toLong())).append(" ms)\n")
            sb.append("  95% under ").append(ms(pct(0.95))).append(" ms, 99% under ").append(ms(pct(0.99))).append(" ms\n")
            sb.append("  slowest ").append(ms(f[f.size - 1])).append(" ms\n")
            val over60 = f.count { it > 16_700_000L }
            val over30 = f.count { it > 33_400_000L }
            sb.append("  over 16.7 ms (below 60 fps) ").append(over60).append(", over 33 ms (below 30 fps) ").append(over30).append('\n')
            val pf = synchronized(lock) { phaseFrames }
            if (pf > 0) {
                val p = synchronized(lock) { phase.copyOf() }
                fun per(i: Int) = ms(p[i] / pf)
                sb.append("  average per frame: input and animation ").append(per(5)).append(" ms, layout ").append(per(0))
                    .append(" ms, drawing on the app thread ").append(per(1)).append(" ms, sync ").append(per(2))
                    .append(" ms, render commands ").append(per(3)).append(" ms, buffer swap ").append(per(4)).append(" ms\n")
            }
            sb.append("  slow frames ").append(slow).append(" (").append(String.format(Locale.US, "%.1f", 100.0 * slow / f.size)).append("%)\n")
        }
        sb.append('\n')
        val blocks = mixBlocks
        if (blocks == 0L) {
            sb.append("Audio: nothing was played while measuring.\n")
        } else {
            val avg = mixTotal / blocks
            val budgetNs = 1024.0 / SR * 1e9
            sb.append("Audio: ").append(blocks).append(" blocks mixed\n")
            sb.append("  average ").append(ms(avg)).append(" ms of ").append(ms(budgetNs.toLong())).append(" ms available (")
                .append(String.format(Locale.US, "%.0f", 100.0 * avg / budgetNs)).append("% busy)\n")
            sb.append("  slowest block ").append(ms(mixMax)).append(" ms\n")
            sb.append("  dropouts ").append(engine.underruns() - underrunBase).append('\n')
        }
        val text = sb.toString().trimEnd()
        lastReport = text
        return text
    }
}

/** Help > Performance report. */
internal fun MainActivity.showPerfReport() {
    @Suppress("DEPRECATION")
    val hz = try { windowManager.defaultDisplay.refreshRate } catch (e: Exception) { 60f }
    if (Perf.measuring) {
        showPerfResult(Perf.stop(this, engine, hz))
        return
    }
    val b = dlgBuilder(this).setTitle("Performance report")
        .setMessage(
            "Measures how smoothly Concerto draws and plays.\n\n" +
                "1. Tap Start.\n" +
                "2. Open a project, press Play and let it run for 30 seconds or more. Leave the screen alone.\n" +
                "3. Open Help > Performance report again to see the numbers.\n\n" + Perf.startupText()
        )
        .setPositiveButton("Start") { _, _ ->
            Perf.start(this, engine)
            toast("Measuring. Play a project, then open this report again.")
        }
        .setNegativeButton("Close", null)
    Perf.lastReport?.let { last -> b.setNeutralButton("Last result") { _, _ -> showPerfResult(last) } }
    b.show()
}

internal fun MainActivity.showPerfResult(text: String) {
    dlgBuilder(this).setTitle("Performance report").setMessage(text)
        .setPositiveButton("Copy") { _, _ ->
            (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
                .setPrimaryClip(ClipData.newPlainText("Concerto performance report", text))
            toast("Copied.")
        }
        .setNegativeButton("Close", null).show()
}
