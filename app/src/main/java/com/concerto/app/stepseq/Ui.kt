package com.concerto.app.stepseq

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.View
import android.widget.TextView
import kotlin.math.cos
import kotlin.math.sin

object Ic {
    const val PLAY = 0
    const val STOP = 1
    const val UNDO = 2
    const val MORE = 3
    const val ADDBAR = 4
    const val CLOSE = 5
    const val BACK = 6
    const val PLUS = 7
    const val FOLDER = 8
    const val FOLDERPLUS = 9
    const val CHECK = 10
    const val NOTE = 11
}

fun ripple(ctx: Context, color: Int, radiusDp: Int, border: Int = 0): RippleDrawable {
    val d = ctx.resources.displayMetrics.density
    val g = GradientDrawable().apply {
        setColor(color)
        cornerRadius = radiusDp * d
        if (border != 0) setStroke(Math.max(1, d.toInt()), border)
    }
    return RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), g, null)
}

fun chip(ctx: Context, label: String, color: Int = C.BTN, textColor: Int = C.TEXT, click: (View) -> Unit): TextView {
    val d = ctx.resources.displayMetrics.density
    return TextView(ctx).apply {
        text = label
        textSize = 13f
        setTextColor(textColor)
        gravity = Gravity.CENTER
        setPadding((12 * d).toInt(), 0, (12 * d).toInt(), 0)
        background = ripple(ctx, color, 8)
        setOnClickListener(click)
    }
}

/** A small button with an icon drawn in code, so it looks the same on every device. */
class IconButton(ctx: Context, var icon: Int, private val fillColor: Int = C.BTN, private val tint: Int = C.TEXT) : View(ctx) {
    private val d = resources.displayMetrics.density
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val path = Path()
    private val r = RectF()

    init {
        background = ripple(ctx, fillColor, 8)
        isClickable = true
    }

    fun set(i: Int) {
        if (i != icon) { icon = i; invalidate() }
    }

    override fun onDraw(c: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val u = Math.min(width, height) / 2f
        p.color = tint
        p.style = Paint.Style.STROKE
        p.strokeWidth = 2f * d
        when (icon) {
            Ic.PLAY -> {
                p.style = Paint.Style.FILL
                path.reset()
                path.moveTo(cx - u * 0.28f, cy - u * 0.42f)
                path.lineTo(cx + u * 0.44f, cy)
                path.lineTo(cx - u * 0.28f, cy + u * 0.42f)
                path.close()
                c.drawPath(path, p)
            }
            Ic.STOP -> {
                p.style = Paint.Style.FILL
                r.set(cx - u * 0.34f, cy - u * 0.34f, cx + u * 0.34f, cy + u * 0.34f)
                c.drawRoundRect(r, 2f * d, 2f * d, p)
            }
            Ic.UNDO -> {
                val rad = u * 0.40f
                r.set(cx - rad, cy - rad + u * 0.06f, cx + rad, cy + rad + u * 0.06f)
                c.drawArc(r, -160f, 250f, false, p)
                val th = Math.toRadians(-160.0)
                val px = cx + (rad * cos(th)).toFloat()
                val py = cy + u * 0.06f + (rad * sin(th)).toFloat()
                val rx = sin(th).toFloat()
                val ry = (-cos(th)).toFloat()
                val qx = cos(th).toFloat()
                val qy = sin(th).toFloat()
                val len = u * 0.34f
                p.style = Paint.Style.FILL
                path.reset()
                path.moveTo(px + rx * len * 0.7f, py + ry * len * 0.7f)
                path.lineTo(px - rx * len * 0.3f + qx * len * 0.65f, py - ry * len * 0.3f + qy * len * 0.65f)
                path.lineTo(px - rx * len * 0.3f - qx * len * 0.65f, py - ry * len * 0.3f - qy * len * 0.65f)
                path.close()
                c.drawPath(path, p)
            }
            Ic.MORE -> {
                p.style = Paint.Style.FILL
                for (k in -1..1) c.drawCircle(cx, cy + k * u * 0.36f, 1.9f * d, p)
            }
            Ic.ADDBAR -> {
                p.color = 0xFF1A1208.toInt()
                p.strokeWidth = 2.2f * d
                c.drawLine(cx - u * 0.2f, cy - u * 0.3f, cx + u * 0.2f, cy - u * 0.3f, p)
                c.drawLine(cx, cy - u * 0.5f, cx, cy - u * 0.1f, p)
                p.style = Paint.Style.FILL
                r.set(cx - u * 0.5f, cy + u * 0.12f, cx + u * 0.5f, cy + u * 0.5f)
                c.drawRoundRect(r, 2f * d, 2f * d, p)
            }
            Ic.CLOSE -> {
                val k = u * 0.32f
                c.drawLine(cx - k, cy - k, cx + k, cy + k, p)
                c.drawLine(cx + k, cy - k, cx - k, cy + k, p)
            }
            Ic.BACK -> {
                val k = u * 0.3f
                path.reset()
                path.moveTo(cx + k * 0.5f, cy - k)
                path.lineTo(cx - k * 0.6f, cy)
                path.lineTo(cx + k * 0.5f, cy + k)
                c.drawPath(path, p)
            }
            Ic.PLUS -> {
                val k = u * 0.36f
                c.drawLine(cx - k, cy, cx + k, cy, p)
                c.drawLine(cx, cy - k, cx, cy + k, p)
            }
            Ic.CHECK -> {
                val k = u * 0.34f
                path.reset()
                path.moveTo(cx - k, cy + k * 0.05f)
                path.lineTo(cx - k * 0.3f, cy + k * 0.7f)
                path.lineTo(cx + k, cy - k * 0.6f)
                c.drawPath(path, p)
            }
            Ic.FOLDER, Ic.FOLDERPLUS -> {
                val w = u * 0.56f
                val h = u * 0.42f
                path.reset()
                path.moveTo(cx - w, cy - h * 0.6f)
                path.lineTo(cx - w, cy + h)
                path.lineTo(cx + w, cy + h)
                path.lineTo(cx + w, cy - h * 0.6f)
                path.lineTo(cx + w * 0.1f, cy - h * 0.6f)
                path.lineTo(cx - w * 0.1f, cy - h)
                path.lineTo(cx - w, cy - h)
                path.close()
                p.strokeWidth = 1.7f * d
                c.drawPath(path, p)
                if (icon == Ic.FOLDERPLUS) {
                    c.drawLine(cx - w * 0.3f, cy + h * 0.2f, cx + w * 0.3f, cy + h * 0.2f, p)
                    c.drawLine(cx, cy - h * 0.2f, cx, cy + h * 0.6f, p)
                }
            }
            Ic.NOTE -> {
                p.style = Paint.Style.FILL
                c.drawCircle(cx - u * 0.18f, cy + u * 0.32f, u * 0.2f, p)
                p.style = Paint.Style.STROKE
                p.strokeWidth = 1.8f * d
                c.drawLine(cx + u * 0.02f, cy + u * 0.32f, cx + u * 0.02f, cy - u * 0.42f, p)
                c.drawLine(cx + u * 0.02f, cy - u * 0.42f, cx + u * 0.36f, cy - u * 0.2f, p)
            }
        }
    }
}
