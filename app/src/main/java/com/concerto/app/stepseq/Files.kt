package com.concerto.app.stepseq

import java.io.ByteArrayOutputStream

object Files {
    private fun le32(o: ByteArrayOutputStream, v: Int) {
        o.write(v and 255); o.write((v shr 8) and 255); o.write((v shr 16) and 255); o.write((v shr 24) and 255)
    }

    private fun le16(o: ByteArrayOutputStream, v: Int) {
        o.write(v and 255); o.write((v shr 8) and 255)
    }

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
}
