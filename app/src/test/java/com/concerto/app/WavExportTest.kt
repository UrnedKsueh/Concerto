package com.concerto.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream

class WavExportTest {

    @Test
    fun testFramesCalculation() {
        val project = Project()
        val track = Track(1, "Track", 0xFF0000FF.toInt())
        val pcm = FloatArray(44100) { 0.5f }
        val clip = Clip(1, pcm, "Clip", 0.0, 0.0, 1.0, buildPeaks(pcm))
        track.clips.add(clip)
        project.tracks.add(track)

        val frames = WavExport.frames(project)
        assertEquals(44100L, frames)
    }

    @Test
    fun testWavWrite16Bit() {
        val project = Project()
        val track = Track(1, "Track", 0xFF0000FF.toInt())
        val pcm = FloatArray(4410) { 0.2f }
        val clip = Clip(1, pcm, "Clip", 0.0, 0.0, 0.1, buildPeaks(pcm))
        track.clips.add(clip)
        project.tracks.add(track)

        val bos = ByteArrayOutputStream()
        WavExport.write(project, bos, float32 = false) { }
        val bytes = bos.toByteArray()

        // 44-byte header + 4410 frames * 2 channels * 2 bytes = 44 + 17640 = 17684 bytes
        assertEquals(44 + 4410 * 2 * 2, bytes.size)
        assertEquals('R'.code.toByte(), bytes[0])
        assertEquals('I'.code.toByte(), bytes[1])
        assertEquals('F'.code.toByte(), bytes[2])
        assertEquals('F'.code.toByte(), bytes[3])
    }

    private fun sample(bytes: ByteArray, frame: Int): Int =
        ((bytes[44 + frame * 4 + 1].toInt() shl 8) or (bytes[44 + frame * 4].toInt() and 0xFF)).toShort().toInt()

    private fun twoTracks(): Pair<Project, Track> {
        val project = Project()
        val a = Track(1, "Drums", 0xFF0000FF.toInt())
        val pa = FloatArray(44100) { 0.2f }
        a.clips.add(Clip(1, pa, "A", 0.0, 0.0, 1.0, buildPeaks(pa)))
        val b = Track(2, "Bass", 0xFF00FF00.toInt())
        val pb = FloatArray(22050) { 0.4f }
        b.clips.add(Clip(2, pb, "B", 0.0, 0.0, 0.5, buildPeaks(pb)))
        project.tracks.add(a)
        project.tracks.add(b)
        return project to a
    }

    @Test
    fun testRangeWritesOnlyTheChosenFrames() {
        val (project, _) = twoTracks()
        val bos = ByteArrayOutputStream()
        WavExport.writeRange(project, bos, 0, 11025L, 22050L, null) { }
        assertEquals(44 + 11025 * 2 * 2, bos.toByteArray().size)
    }

    @Test
    fun testStemHasTheFullLengthAndOnlyItsOwnTrack() {
        val (project, drums) = twoTracks()
        val total = WavExport.frames(project)
        val mix = ByteArrayOutputStream()
        WavExport.writeRange(project, mix, 0, 0L, total, null) { }
        val stem = ByteArrayOutputStream()
        WavExport.writeRange(project, stem, 0, 0L, total, drums) { }
        assertEquals(mix.toByteArray().size, stem.toByteArray().size)
        // Early on both tracks sound in the mix (0.2 + 0.4), the stem holds the drums alone (0.2).
        val mixed = sample(mix.toByteArray(), 100) / 32768.0
        val alone = sample(stem.toByteArray(), 100) / 32768.0
        assertEquals(0.6, mixed, 0.02)
        assertEquals(0.2, alone, 0.02)
        // After the short track ends the two agree.
        assertEquals(sample(mix.toByteArray(), 30000).toDouble(), sample(stem.toByteArray(), 30000).toDouble(), 2.0)
    }

    private fun toneProject(freq: Double, amp: Double, seconds: Double = 1.0): Project {
        val project = Project()
        val track = Track(1, "Track", 0xFF0000FF.toInt())
        val pcm = FloatArray((SR * seconds).toInt()) { (amp * Math.sin(2 * Math.PI * freq * it / SR)).toFloat() }
        track.clips.add(Clip(1, pcm, "Clip", 0.0, 0.0, seconds, buildPeaks(pcm)))
        project.tracks.add(track)
        return project
    }

    private fun leftSample(bytes: ByteArray, frame: Int): Int =
        ((bytes[44 + frame * 4 + 1].toInt() shl 8) or (bytes[44 + frame * 4].toInt() and 0xFF)).toShort().toInt()

    @Test
    fun testOtherSampleRateKeepsPitchAndLevel() {
        val project = toneProject(1000.0, 0.5)
        val rate = if (SR == 44100) 48000 else 44100
        val bos = ByteArrayOutputStream()
        WavExport.writeWith(project, bos, ExportOptions(fmt = 0, rate = rate, dither = 0), 0L, WavExport.frames(project), null) { }
        val bytes = bos.toByteArray()
        assertEquals(44 + rate * 4, bytes.size)
        val headerRate = (bytes[24].toInt() and 0xFF) or ((bytes[25].toInt() and 0xFF) shl 8) or ((bytes[26].toInt() and 0xFF) shl 16)
        assertEquals(rate, headerRate)
        // A 1 kHz tone still crosses zero upwards 1000 times a second, and keeps its height.
        var crossings = 0
        var peak = 0
        for (f in 2000 until rate - 2000) {
            val a = leftSample(bytes, f - 1)
            val b = leftSample(bytes, f)
            if (a < 0 && b >= 0) crossings++
            if (Math.abs(b) > peak) peak = Math.abs(b)
        }
        assertEquals(1000.0 * (rate - 4000) / rate, crossings.toDouble(), 2.0)
        assertEquals(16384.0, peak.toDouble(), 200.0)
    }

    @Test
    fun testNormalizeBringsThePeakTo1dBUnderFullScale() {
        val project = toneProject(440.0, 0.2)
        val bos = ByteArrayOutputStream()
        WavExport.writeWith(project, bos, ExportOptions(fmt = 0, normalize = true, dither = 0), 0L, WavExport.frames(project), null) { }
        val bytes = bos.toByteArray()
        var peak = 0
        for (f in 0 until SR) if (Math.abs(leftSample(bytes, f)) > peak) peak = Math.abs(leftSample(bytes, f))
        // -1 dB is 0.8913 of full scale, which is 29205 in 16 bits.
        assertEquals(29205.0, peak.toDouble(), 60.0)
    }

    @Test
    fun testExportStopsWhenCancelled() {
        val project = toneProject(440.0, 0.2)
        val cancel = java.util.concurrent.atomic.AtomicBoolean(true)
        var stopped = false
        try {
            WavExport.writeWith(project, ByteArrayOutputStream(), ExportOptions(fmt = 0, cancel = cancel), 0L, WavExport.frames(project), null) { }
        } catch (e: java.util.concurrent.CancellationException) {
            stopped = true
        }
        assertTrue(stopped)
    }
}
