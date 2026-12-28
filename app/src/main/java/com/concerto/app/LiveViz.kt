package com.concerto.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.view.View
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin

class LiveViz(ctx: Context, private val fx: RtEffect) : View(ctx) {
    private val d = resources.displayMetrics.density
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2f * d; color = 0xFFF6D365.toInt() }
    private val bar = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFF6D365.toInt() }
    private val grid = Paint().apply { color = 0xFF2A303C.toInt(); strokeWidth = d }
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF8A93A6.toInt(); textSize = 10f * d }
    private val path = Path()
    private var seen = -1
    private var response = FloatArray(0)

    private val watch = object : Runnable {
        override fun run() {
            if (seen != fx.version) invalidate()
            postDelayed(this, 80)
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        post(watch)
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(watch)
        super.onDetachedFromWindow()
    }

    override fun onDraw(c: Canvas) {
        c.drawColor(0xFF14171F.toInt())
        val changed = seen != fx.version
        seen = fx.version
        when (fx.type) {
            RtFx.BASS, RtFx.FILT -> {
                if (changed || response.isEmpty()) response = measure()
                drawResponse(c)
            }
            RtFx.DELAY -> drawEchoes(c)
            RtFx.REV -> drawDecay(c)
        }
    }

    private fun measure(): FloatArray {
        val copy: RtEffect = if (fx.type == RtFx.BASS) BassTrebleFx() else FilterFx()
        for (def in fx.defs) copy.set(def.key, fx.get(def.key))
        val n = 4096
        val buf = FloatArray(n * 2)
        buf[0] = 1f
        buf[1] = 1f
        copy.run(buf, n, 0L)
        return FloatArray(100) { k ->
            val w = 2.0 * Math.PI * 20.0 * 1000.0.pow(k / 99.0) / SR
            var re = 0.0
            var im = 0.0
            for (i in 0 until n) {
                re += buf[i * 2] * cos(w * i)
                im -= buf[i * 2] * sin(w * i)
            }
            (20.0 * log10(hypot(re, im).coerceAtLeast(1e-6))).toFloat()
        }
    }

    private fun drawResponse(c: Canvas) {
        fun y(db: Float) = height * (0.5f - db.coerceIn(-36f, 36f) / 80f)
        for (db in listOf(-24f, -12f, 0f, 12f, 24f)) {
            c.drawLine(0f, y(db), width.toFloat(), y(db), grid)
            c.drawText(db.toInt().toString(), 4f * d, y(db) - 2f * d, label)
        }
        path.rewind()
        for (i in response.indices) {
            val x = width * i / (response.size - 1f)
            if (i == 0) path.moveTo(x, y(response[i])) else path.lineTo(x, y(response[i]))
        }
        c.drawPath(path, line)
        c.drawText("20 Hz", 4f * d, height - 4f * d, label)
        c.drawText("20 kHz", width - 40f * d, height - 4f * d, label)
    }

    private fun drawEchoes(c: Canvas) {
        val time = fx.get("time") / 1000f
        val feedback = fx.get("feedback") / 100f
        val mix = fx.get("mix") / 100f
        val pingPong = fx.get("pingpong") >= 0.5f
        val base = height - 18f * d
        val top = base - 8f * d
        bar.color = 0xFFE8ECF4.toInt()
        c.drawRect(8f * d, base - top * (1f - mix), 14f * d, base, bar)
        var level = mix
        for (k in 1..8) {
            val x = 8f * d + (width - 24f * d) * k / 8f
            bar.color = if (pingPong && k % 2 == 0) 0xFF5B8CFF.toInt() else 0xFFF6D365.toInt()
            c.drawRect(x - 3f * d, base - top * level, x + 3f * d, base, bar)
            level *= feedback
        }
        c.drawText("Echoes, one every " + Math.round(time * 1000) + " ms", 4f * d, height - 4f * d, label)
    }

    private fun drawDecay(c: Canvas) {
        val room = fx.get("room") / 100f
        val reverb = fx.get("reverb") / 100f
        val damping = fx.get("damping") / 100f
        val pre = fx.get("predelay") / 200f
        val base = height - 18f * d
        val top = base - 8f * d
        val start = 12f * d + width * 0.15f * pre
        val tail = (width - start) * (0.2f + 0.45f * reverb + 0.35f * room)
        bar.color = 0xFFE8ECF4.toInt()
        c.drawRect(6f * d, base - top, 10f * d, base, bar)
        bar.color = 0xFFF6D365.toInt()
        for (i in 0 until 48) {
            val t = i / 47f
            val level = 0.8f * (1f - t).pow(1.5f + 2f * damping) * (0.75f + 0.25f * sin(i * 2.3f))
            val x = start + tail * t
            c.drawRect(x, base - top * level, x + 2f * d, base, bar)
        }
        c.drawText("Reverb tail (illustration)", 4f * d, height - 4f * d, label)
    }
}
