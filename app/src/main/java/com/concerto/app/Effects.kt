package com.concerto.app

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.pow

object Effects {
    private const val NORMALIZE_TARGET = 0.891f

    fun region(c: Clip): FloatArray = slice(c, c.pcm)

    fun regionRight(c: Clip): FloatArray? = c.right?.let { slice(c, it) }

    private fun slice(c: Clip, src: FloatArray): FloatArray {
        val size = src.size
        val from = (c.off * SR).toInt().coerceIn(0, size)
        val to = (from + (c.dur * SR).toInt()).coerceIn(from, size)
        return src.copyOfRange(from, to)
    }

    fun gain(src: FloatArray, db: Double): FloatArray {
        val g = 10.0.pow(db / 20.0).toFloat()
        return FloatArray(src.size) { src[it] * g }
    }

    /** The fade runs over total samples. offset is where src starts inside that span. */
    fun fadeIn(src: FloatArray, offset: Int = 0, total: Int = src.size): FloatArray {
        val span = max(1, total - 1).toFloat()
        return FloatArray(src.size) { src[it] * ((offset + it) / span).coerceIn(0f, 1f) }
    }

    fun fadeOut(src: FloatArray, offset: Int = 0, total: Int = src.size): FloatArray {
        val span = max(1, total - 1).toFloat()
        return FloatArray(src.size) { src[it] * (1f - (offset + it) / span).coerceIn(0f, 1f) }
    }

    fun normalizeGain(src: FloatArray, other: FloatArray? = null): Float? {
        var peak = 0f
        for (v in src) peak = max(peak, abs(v))
        if (other != null) for (v in other) peak = max(peak, abs(v))
        if (peak < 0.00001f) return null
        return NORMALIZE_TARGET / peak
    }

    fun scale(src: FloatArray, g: Float): FloatArray = FloatArray(src.size) { src[it] * g }

    fun reverse(src: FloatArray): FloatArray = FloatArray(src.size) { src[src.size - 1 - it] }
}
