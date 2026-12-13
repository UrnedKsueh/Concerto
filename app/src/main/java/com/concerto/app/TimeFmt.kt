package com.concerto.app

import java.util.Locale

/**
 * The time formats offered by the clock dropdown (and used by the Selection and Duration boxes).
 * NAMES is the menu, in order; the index is what Prefs.timeFormat stores. Everything is worked out
 * from a whole number of samples, so rounding never shows 60 seconds or a wrong frame.
 */
object TimeFmt {
    const val DEFAULT = 4 // hh:mm:ss + hundredths
    private const val TICKS_PER_BEAT = 480

    val NAMES = listOf(
        "seconds",
        "seconds + milliseconds",
        "hh:mm:ss",
        "dd:hh:mm:ss",
        "hh:mm:ss + hundredths",
        "hh:mm:ss + milliseconds",
        "hh:mm:ss + samples",
        "samples",
        "hh:mm:ss + film frames (24 fps)",
        "Film frames (24 fps)",
        "hh:mm:ss + NTSC drop frames",
        "hh:mm:ss + NTSC non-drop frames",
        "NTSC frames",
        "hh:mm:ss + PAL frames (25 fps)",
        "PAL frames (25 fps)",
        "hh:mm:ss + CDDA frames (75 fps)",
        "CDDA frames (75 fps)",
        "bar:beat",
        "bar:beat:tick"
    )

    private fun f(fmt: String, vararg a: Any) = String.format(Locale.US, fmt, *a)

    /** 00h00m00s for a whole number of seconds. */
    private fun hms(sec: Long) = f("%02dh%02dm%02ds", sec / 3600, sec / 60 % 60, sec % 60)

    /** A frame count at fps frames a second, shown as hh:mm:ss + frames. */
    private fun withFrames(frames: Long, fps: Int) = f("%s + %02d frames", hms(frames / fps), frames % fps)

    /** NTSC video runs at 30000/1001 frames a second. */
    private fun ntscFrames(smp: Long) = smp * 30000L / (SR * 1001L)

    /** NTSC drop-frame timecode: frame numbers 0 and 1 are skipped each minute, except every tenth. */
    private fun dropFrame(frames: Long): String {
        val tens = frames / 17982L
        val m = frames % 17982L
        val adj = frames + 18L * tens + (if (m > 1L) 2L * ((m - 2L) / 1798L) else 0L)
        return f("%02dh%02dm%02ds + %02d frames", adj / 108000L, adj / 1800L % 60, adj / 30L % 60, adj % 30L)
    }

    fun format(index: Int, t: Double, bpm: Double, beatsPerBar: Int = 4): String {
        val smp = if (t.isNaN() || t < 0.0) 0L else Math.round(t * SR)
        val sec = smp / SR
        return when (index) {
            0 -> f("%06d s", sec)
            1 -> f("%06d.%03d s", sec, smp * 1000L / SR % 1000L)
            2 -> hms(sec)
            3 -> f("%02dd%02dh%02dm%02ds", sec / 86400, sec / 3600 % 24, sec / 60 % 60, sec % 60)
            4 -> f("%02dh%02dm%02d.%02ds", sec / 3600, sec / 60 % 60, sec % 60, smp * 100L / SR % 100L)
            5 -> f("%02dh%02dm%02d.%03ds", sec / 3600, sec / 60 % 60, sec % 60, smp * 1000L / SR % 1000L)
            6 -> f("%s + %05d samples", hms(sec), smp % SR)
            7 -> f("%08d samples", smp)
            8 -> withFrames(smp * 24L / SR, 24)
            9 -> f("%06d frames", smp * 24L / SR)
            10 -> dropFrame(ntscFrames(smp))
            11 -> withFrames(ntscFrames(smp), 30)
            12 -> f("%06d frames", ntscFrames(smp))
            13 -> withFrames(smp * 25L / SR, 25)
            14 -> f("%06d frames", smp * 25L / SR)
            15 -> withFrames(smp * 75L / SR, 75)
            16 -> f("%06d frames", smp * 75L / SR)
            17, 18 -> {
                // Bars and beats count from 1, ticks from 0.
                val beats = smp.toDouble() / SR * (if (bpm > 0.0) bpm else 120.0) / 60.0
                val whole = Math.floor(beats + 1e-9).toLong()
                val per = maxOf(1, beatsPerBar).toLong()
                val bar = whole / per + 1
                val beat = whole % per + 1
                val tick = ((beats - whole) * TICKS_PER_BEAT).toLong().coerceIn(0L, TICKS_PER_BEAT - 1L)
                if (index == 17) f("%03d bar %02d beat", bar, beat)
                else f("%03d bar %02d beat %03d", bar, beat, tick)
            }
            else -> format(DEFAULT, t, bpm, beatsPerBar)
        }
    }
}
