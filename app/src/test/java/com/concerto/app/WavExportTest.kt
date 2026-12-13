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
}
