package com.concerto.app.pianoroll

import java.io.ByteArrayOutputStream

/** Writes the two audio formats Concerto and other apps can open. */
object Files {
    private fun le32(o: ByteArrayOutputStream, v: Int) {
        o.write(v and 255); o.write((v shr 8) and 255); o.write((v shr 16) and 255); o.write((v shr 24) and 255)
    }

    private fun le16(o: ByteArrayOutputStream, v: Int) {
        o.write(v and 255); o.write((v shr 8) and 255)
    }

    /** 16-bit stereo WAV at 44100 Hz. */
    fun wav(l: FloatArray, r: FloatArray): ByteArray {
        val n = l.size
        val data = n * 4
        val o = ByteArrayOutputStream(44 + data)
        o.write("RIFF".toByteArray()); le32(o, 36 + data); o.write("WAVE".toByteArray())
        o.write("fmt ".toByteArray()); le32(o, 16); le16(o, 1); le16(o, 2); le32(o, SR); le32(o, SR * 4); le16(o, 4); le16(o, 16)
        o.write("data".toByteArray()); le32(o, data)
        for (i in 0 until n) {
            le16(o, (l[i].coerceIn(-1f, 1f) * 32767f).toInt())
            le16(o, (r[i].coerceIn(-1f, 1f) * 32767f).toInt())
        }
        return o.toByteArray()
    }

    private fun vlq(o: ByteArrayOutputStream, value: Int) {
        var v = value
        val stack = ArrayList<Int>()
        stack.add(v and 0x7F)
        v = v shr 7
        while (v > 0) { stack.add((v and 0x7F) or 0x80); v = v shr 7 }
        for (i in stack.indices.reversed()) o.write(stack[i])
    }

    /** A type 0 MIDI file, so the notes can go into any other synth. */
    fun midi(p: Pattern): ByteArray {
        val ppq = 480
        class Ev(val tick: Int, val on: Boolean, val pitch: Int, val vel: Int)
        val evs = ArrayList<Ev>()
        for (n in p.notes) {
            val a = Math.round(n.start * ppq).toInt()
            val b = maxOf(a + 1, Math.round((n.start + n.len) * ppq).toInt())
            evs.add(Ev(a, true, n.pitch, n.vel))
            evs.add(Ev(b, false, n.pitch, 0))
        }
        // Note offs first at the same tick so repeated notes do not run together.
        evs.sortWith(compareBy<Ev>({ it.tick }, { if (it.on) 1 else 0 }))
        val t = ByteArrayOutputStream()
        vlq(t, 0); t.write(0xFF); t.write(0x51); t.write(3)
        val us = 60_000_000 / p.bpm
        t.write((us shr 16) and 255); t.write((us shr 8) and 255); t.write(us and 255)
        vlq(t, 0); t.write(0xFF); t.write(0x58); t.write(4); t.write(4); t.write(2); t.write(24); t.write(8)
        var last = 0
        for (e in evs) {
            vlq(t, e.tick - last)
            last = e.tick
            t.write(if (e.on) 0x90 else 0x80)
            t.write(e.pitch and 0x7F)
            t.write(e.vel and 0x7F)
        }
        vlq(t, 0); t.write(0xFF); t.write(0x2F); t.write(0)
        val body = t.toByteArray()
        val o = ByteArrayOutputStream()
        o.write("MThd".toByteArray())
        o.write(byteArrayOf(0, 0, 0, 6, 0, 0, 0, 1, (ppq shr 8).toByte(), (ppq and 255).toByte()))
        o.write("MTrk".toByteArray())
        o.write(byteArrayOf((body.size shr 24).toByte(), (body.size shr 16).toByte(), (body.size shr 8).toByte(), body.size.toByte()))
        o.write(body)
        return o.toByteArray()
    }
}
