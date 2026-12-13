package com.concerto.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

class ProjectFileTest {

    @Test
    fun testCaptureAndReadProject() {
        val project = Project()
        val track = Track(1, "Test Track", 0xFF00FF00.toInt())
        val pcm = FloatArray(44100) { 0.1f }
        val clip = Clip(10, pcm, "Test Clip", 0.0, 0.0, 1.0, buildPeaks(pcm))
        track.clips.add(clip)
        project.tracks.add(track)

        val saved = ProjectFile.capture(project)
        assertNotNull(saved.json)
        assertEquals(1, saved.assets.size)

        val bos = ByteArrayOutputStream()
        ProjectFile.write(saved, bos)

        val bis = ByteArrayInputStream(bos.toByteArray())
        val loaded = ProjectFile.read(bis)

        assertEquals(1, loaded.tracks.size)
        assertEquals("Test Track", loaded.tracks[0].name)
        assertEquals(1, loaded.tracks[0].clips.size)
        assertEquals("Test Clip", loaded.tracks[0].clips[0].name)
    }
}
