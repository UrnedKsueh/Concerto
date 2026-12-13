package com.concerto.app

import android.content.res.Resources
import android.graphics.Typeface

/** The interface font. Like SR it is read once when the app starts, so a new choice applies after a restart. */
object AppFont {
    val FACES = listOf("Roboto", "Serif", "Monospace")
    var face = "Roboto"
        private set
    private var locked = false

    fun lock(saved: String) {
        if (locked) return
        locked = true
        face = if (saved in FACES) saved else "Roboto"
    }

    /** The typeface for text drawn straight on a canvas (ruler, clip names, meters). */
    fun canvas(): Typeface = when (face) {
        "Serif" -> Typeface.SERIF
        "Monospace" -> Typeface.MONOSPACE
        else -> Typeface.DEFAULT
    }

    /** A theme overlay that sets the font family for every normal view, or null for the default font. */
    fun overlay(): Int? = when (face) {
        "Serif" -> R.style.FontSerif
        "Monospace" -> R.style.FontMono
        else -> null
    }

    /** Applies the font to a theme. Call it before any view is made from that theme. */
    fun applyTo(theme: Resources.Theme) {
        overlay()?.let { theme.applyStyle(it, true) }
    }
}
