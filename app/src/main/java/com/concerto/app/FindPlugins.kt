package com.concerto.app

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import kotlin.math.min

/**
 * "Find plugins": one window with a category list on the left and a grid of cards on the right.
 * Plugins lists the Concerto plugin apps found on this device, where each one is trusted (switched on) or not.
 * Only trusted plugins show up in the Generate and Effect menus. Built-in and Live list the effects that
 * come with Concerto and let the person show or hide each one in the menus. The list refreshes by itself when
 * the person comes back from installing a plugin.
 */
fun showFindPlugins(act: Activity, onPluginManager: () -> Unit, onChanged: () -> Unit) {
    val d = act.resources.displayMetrics.density
    fun dp(v: Int) = (v * d).toInt()
    val vc = dialogContext(act)
    val screenW = act.resources.displayMetrics.widthPixels
    val screenH = act.resources.displayMetrics.heightPixels
    val wide = screenW >= dp(700)
    val cols = if (screenW >= dp(760)) 2 else 1
    val winW = min((screenW * 0.94f).toInt(), dp(980))
    val winH = min((screenH * 0.9f).toInt(), dp(680))

    val cats = listOf("Plugins", "Built-in effects", "Live effects")
    val catIcons = intArrayOf(R.drawable.ic_plug, R.drawable.ic_fx, R.drawable.ic_play)
    var cat = 0
    val disabled = HashSet(act.getSharedPreferences("ui", Activity.MODE_PRIVATE).getStringSet("fxoff", emptySet()) ?: emptySet())

    val root = object : LinearLayout(vc) {
        var refresh: (() -> Unit)? = null
        override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
            super.onWindowFocusChanged(hasWindowFocus)
            if (hasWindowFocus) refresh?.invoke()
        }
    }
    root.orientation = LinearLayout.VERTICAL
    root.minimumHeight = winH
    root.minimumWidth = winW

    fun round(color: Int, r: Int = 8, stroke: Int = 0): GradientDrawable = GradientDrawable().apply {
        cornerRadius = dp(r).toFloat()
        setColor(color)
        if (stroke != 0) setStroke(dp(1), stroke)
    }

    fun pill(text: String, filled: Boolean, onTap: () -> Unit) = TextView(vc).apply {
        this.text = text
        textSize = 14f
        gravity = Gravity.CENTER
        setTypeface(typeface, Typeface.BOLD)
        setTextColor(if (filled) Color.WHITE else C.TEXT)
        background = round(if (filled) C.ACC else C.m(0xFF2A3140.toInt()), 6)
        setPadding(dp(12), dp(9), dp(12), dp(9))
        setOnClickListener { onTap() }
    }

    // ---- title bar ----
    val titleBar = LinearLayout(vc).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(16), dp(12), dp(8), dp(12))
    }
    titleBar.addView(TextView(vc).apply {
        text = "Find plugins"
        textSize = 17f
        setTypeface(typeface, Typeface.BOLD)
        setTextColor(C.TEXT)
    }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
    root.addView(titleBar)
    root.addView(View(vc).apply { setBackgroundColor(C.LINE) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1))

    // ---- body: category list and card grid ----
    val side = LinearLayout(vc).apply {
        orientation = if (wide) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
        setPadding(dp(8), dp(8), dp(8), dp(8))
    }
    val grid = LinearLayout(vc).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(12), dp(12), dp(12), dp(4))
    }
    val gridScroll = ScrollView(vc).apply { addView(grid); setBackgroundColor(C.BG) }

    val body = LinearLayout(vc).apply { orientation = if (wide) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL }
    if (wide) {
        body.addView(ScrollView(vc).apply { addView(side) }, LinearLayout.LayoutParams(dp(220), ViewGroup.LayoutParams.MATCH_PARENT))
    } else {
        body.addView(HorizontalScrollView(vc).apply { isHorizontalScrollBarEnabled = false; addView(side) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }
    body.addView(gridScroll, if (wide) LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
    else LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
    root.addView(body, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

    // ---- footer ----
    val footer = LinearLayout(vc).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(12), dp(10), dp(12), dp(10))
    }
    root.addView(View(vc).apply { setBackgroundColor(C.LINE) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1))
    root.addView(footer)

    /** One card: a picture tile, the name, a short description, and one button underneath. */
    fun card(icon: Int, tint: Int, name: String, desc: String, button: View, appIcon: android.graphics.drawable.Drawable? = null): View {
        val c = LinearLayout(vc).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(12), dp(12), dp(12), dp(12))
            background = round(C.PANEL, 10, C.LINE)
        }
        val tile = FrameLayout(vc).apply { background = round(if (appIcon != null) C.m(0xFF2A3140.toInt()) else tint, 10) }
        if (appIcon != null) {
            tile.addView(ImageView(vc).apply { setImageDrawable(appIcon) }, FrameLayout.LayoutParams(dp(52), dp(52), Gravity.CENTER))
        } else {
            tile.addView(ImageView(vc).apply {
                setImageResource(icon)
                setColorFilter(Color.WHITE)
            }, FrameLayout.LayoutParams(dp(34), dp(34), Gravity.CENTER))
        }
        c.addView(tile, LinearLayout.LayoutParams(dp(72), dp(72)).apply { rightMargin = dp(12) })
        val col = LinearLayout(vc).apply { orientation = LinearLayout.VERTICAL }
        col.addView(TextView(vc).apply {
            text = name
            textSize = 16f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(C.TEXT)
        })
        col.addView(TextView(vc).apply {
            text = desc
            textSize = 13f
            setTextColor(C.DIM)
            setPadding(0, dp(2), 0, dp(8))
        })
        col.addView(button, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        c.addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        return c
    }

    fun place(cards: List<View>) {
        for (i in cards.indices step cols) {
            val row = LinearLayout(vc).apply { orientation = LinearLayout.HORIZONTAL }
            for (j in 0 until cols) {
                val v = cards.getOrNull(i + j)
                val lp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
                if (j < cols - 1) lp.rightMargin = dp(10)
                row.addView(v ?: View(vc), lp)
            }
            grid.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(10) })
        }
    }

    fun note(t: String) {
        grid.addView(TextView(vc).apply {
            text = t
            textSize = 14f
            setTextColor(C.DIM)
            setPadding(dp(4), dp(8), dp(4), dp(8))
        })
    }

    fun tintFor(name: String): Int {
        val tints = intArrayOf(0xFF3E6BD8.toInt(), 0xFF7A4FD0.toInt(), 0xFF1F8F7A.toInt(), 0xFFC2547A.toInt(), 0xFFB8772B.toInt(), 0xFF4A5A8C.toInt())
        return tints[(name.hashCode() and 0x7fffffff) % tints.size]
    }

    lateinit var fill: () -> Unit

    fun effectCards(names: List<Pair<String, String>>): List<View> = names.map { (n, desc) ->
        val on = n !in disabled
        card(fxIcon(n), tintFor(n), n, desc,
            pill(if (on) "Shown in menus" else "Hidden", on) {
                if (n in disabled) disabled.remove(n) else disabled.add(n)
                FxDefs.setEnabled(act, disabled)
                fill()
            })
    }

    fun pluginCards(): List<View> {
        val found = PluginHost.list(act, true)
        return found.map { p ->
            val trusted = PluginHost.isTrusted(act, p.pkg)
            val kind = if (p.isEffect) "Effect" else "Generator"
            val desc = (if (p.desc.isNotBlank()) p.desc + "\n" else "") + kind + "  ·  " + (if (p.builtin) "Built in" else p.pkg)
            val appIcon = if (p.builtin) null else try { act.packageManager.getApplicationIcon(p.pkg) } catch (e: Exception) { null }
            if (p.builtin) return@map card(R.drawable.ic_plug, tintFor(p.pkg + p.label), p.label, desc, pill("Built in", false) {}, null)
            card(R.drawable.ic_plug, tintFor(p.pkg), p.label, desc,
                pill(if (trusted) "Trusted, remove" else "Trust", !trusted) {
                    if (trusted) {
                        PluginHost.setTrusted(act, p.pkg, false)
                        fill()
                    } else {
                        dlgBuilder(act)
                            .setTitle("Trust " + p.label + "?")
                            .setMessage("This plugin is a separate app with its own permissions. Concerto will send it the tempo, and for an effect the selected audio, and will add the audio it returns to your project.\n\nOnly trust plugins from people you trust.")
                            .setNegativeButton("Cancel", null)
                            .setPositiveButton("Trust") { _, _ ->
                                PluginHost.setTrusted(act, p.pkg, true)
                                fill()
                            }.show()
                    }
                }, appIcon)
        }
    }

    fill = {
        // Category list.
        side.removeAllViews()
        for ((i, name) in cats.withIndex()) {
            val sel = i == cat
            side.addView(TextView(vc).apply {
                text = name
                textSize = 15f
                val ic = vc.getDrawable(catIcons[i])!!.mutate()
                ic.setTint(if (sel) Color.WHITE else C.TEXT)
                ic.setBounds(0, 0, dp(20), dp(20))
                setCompoundDrawables(ic, null, null, null)
                compoundDrawablePadding = dp(10)
                gravity = Gravity.CENTER_VERTICAL
                setTextColor(if (sel) Color.WHITE else C.TEXT)
                if (sel) setTypeface(typeface, Typeface.BOLD)
                background = if (sel) round(C.ACC, 6) else null
                setPadding(dp(14), dp(11), dp(14), dp(11))
                setOnClickListener { cat = i; fill() }
            }, LinearLayout.LayoutParams(
                if (wide) ViewGroup.LayoutParams.MATCH_PARENT else ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { if (!wide) rightMargin = dp(6) else bottomMargin = dp(2) })
        }
        // Cards.
        val y = gridScroll.scrollY
        grid.removeAllViews()
        when (cat) {
            0 -> {
                val cards = pluginCards()
                if (cards.isEmpty()) note("No plugins found yet. Install a Concerto plugin and come back here, it is detected automatically.")
                else place(cards)
            }
            1 -> place(effectCards(
                FxDefs.BUILT_IN.map { it to "Built in to Concerto" } +
                    FxDefs.ALL.map { it.name to (if (it.params.isEmpty()) "Built in, no settings" else "Built in, " + it.params.size + (if (it.params.size == 1) " setting" else " settings")) }
            ))
            else -> place(effectCards(RtFx.STANDARD.map { it.second }.map { "$it (live)" to "Runs live on a track while it plays" }))
        }
        gridScroll.post { gridScroll.scrollTo(0, y) }
    }

    lateinit var dlg: android.app.AlertDialog
    footer.addView(pill("Manage plugins", false) { dlg.dismiss(); onPluginManager() })
    footer.addView(View(vc), LinearLayout.LayoutParams(0, 1, 1f))
    footer.addView(pill("Done", true) { dlg.dismiss() })

    root.refresh = { fill() }
    fill()

    dlg = dlgBuilder(act).setView(root).create()
    dlg.setOnDismissListener { onChanged() }
    dlg.show()
    dlg.window?.setLayout(winW, ViewGroup.LayoutParams.WRAP_CONTENT)
}

/** One icon per effect, picked by what the effect does, so a card's picture matches its name. */
private fun fxIcon(name: String): Int {
    val n = name.removeSuffix(" (live)").lowercase()
    return when (n) {
        "fade in" -> R.drawable.ic_fade_in
        "fade out" -> R.drawable.ic_fade_out
        "normalize" -> R.drawable.ic_bars
        "reverse" -> R.drawable.ic_reverse
        "amplify" -> R.drawable.ic_speaker
        "compressor" -> R.drawable.ic_compress
        "limiter" -> R.drawable.ic_to_top
        "match loudness" -> R.drawable.ic_gain
        "remove dc offset" -> R.drawable.ic_move
        "shaped fade" -> R.drawable.ic_ruler
        "blend clips" -> R.drawable.ic_join
        "blend tracks" -> R.drawable.ic_layers
        "tail fade" -> R.drawable.ic_to_bottom
        "change pitch" -> R.drawable.ic_music
        "deep stretch" -> R.drawable.ic_resample
        "tempo and pitch glide" -> R.drawable.ic_fwd
        "bass and treble" -> R.drawable.ic_fx
        "tone curve eq" -> R.drawable.ic_sweep
        "band eq" -> R.drawable.ic_viz_half
        "amplify selection" -> R.drawable.ic_spectral
        "amplify selection center frequency" -> R.drawable.ic_target
        "delete selection" -> R.drawable.ic_trash
        "delete selection center frequency" -> R.drawable.ic_x
        "high-pass filter" -> R.drawable.ic_arrow_up
        "low-pass filter" -> R.drawable.ic_arrow_down
        "notch filter" -> R.drawable.ic_silence
        "shelf filter" -> R.drawable.ic_list
        "pop remover" -> R.drawable.ic_eraser
        "noise reduction" -> R.drawable.ic_noise
        "repair" -> R.drawable.ic_gear
        "peak rebuild" -> R.drawable.ic_pencil
        "noise gate" -> R.drawable.ic_exit
        "reverb" -> R.drawable.ic_echo
        "equalizer" -> R.drawable.ic_viz_half
        "analyzer" -> R.drawable.ic_spectral
        "filter" -> R.drawable.ic_sweep
        "delay" -> R.drawable.ic_loop
        "vocoder" -> R.drawable.ic_mic
        "tremolo" -> R.drawable.ic_wave
        "invert" -> R.drawable.ic_redo
        "shorten silences" -> R.drawable.ic_trim
        "hard limiter" -> R.drawable.ic_clock
        else -> R.drawable.ic_fx
    }
}
