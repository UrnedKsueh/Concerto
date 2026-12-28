package com.concerto.app

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.ScrollView
import android.widget.TextView

private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
private const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

class MItem(
    val label: String = "",
    val enabled: Boolean = true,
    val checked: Boolean = false,
    val arrow: Boolean = false,
    val children: List<MItem>? = null,
    val separator: Boolean = false,
    val action: (() -> Unit)? = null,
    /** A colour dot (a track colour) or a line icon shown before the label. */
    val dot: Int = 0,
    val icon: Int = 0
)

private val DANGER = 0xFFFF6B6B.toInt()

/** True for menu entries that remove or discard something, so their icon is drawn in red. */
fun isDanger(label: String): Boolean {
    val l = label.lowercase()
    return l.startsWith("delete") || l.startsWith("remove") || l.startsWith("clear") ||
        l.startsWith("revert") || l.startsWith("close project") || l.startsWith("exit") || l.startsWith("stop recording")
}

/** Picks a line icon for a menu entry from its label, so every dropdown and popup has icons. 0 means none fits. */
fun autoIcon(label: String): Int {
    val l = label.lowercase().trim()
    if (l.isEmpty()) return 0
    fun has(vararg k: String) = k.any { l.contains(it) }
    return when {
        l.startsWith("find effect") -> R.drawable.ic_search
        l.startsWith("recent effects") -> R.drawable.ic_clock
        l == "vocoder" -> R.drawable.ic_mic
        l.startsWith("shorten silences") -> R.drawable.ic_silence
        l == "tail fade" || l == "shaped fade" -> R.drawable.ic_fade_out
        l.startsWith("blend ") -> R.drawable.ic_join
        l == "fit project" -> R.drawable.ic_zfit
        l.startsWith("take the tour") -> R.drawable.ic_book
        l.startsWith("what's new") || l == "startup animation" -> R.drawable.ic_spark
        l.startsWith("grid and") -> R.drawable.ic_grid
        l == "pan only" -> R.drawable.ic_hand
        l == "back" -> R.drawable.ic_back
        l == "forward" -> R.drawable.ic_fwd
        l == "projects" -> R.drawable.ic_folder
        l == "file" -> R.drawable.ic_file
        l == "edit" -> R.drawable.ic_pencil
        l == "view" -> R.drawable.ic_eye
        l == "select" -> R.drawable.ic_select_all
        l == "help" -> R.drawable.ic_info
        l == "stop recording" -> R.drawable.ic_stop
        l.startsWith("volume and") -> R.drawable.ic_speaker
        l.startsWith("fading") -> R.drawable.ic_fade_in
        l.startsWith("pitch and tempo") -> R.drawable.ic_music
        l.startsWith("eq and") -> R.drawable.ic_fx
        l.startsWith("noise removal") -> R.drawable.ic_eraser
        l.startsWith("delay and") -> R.drawable.ic_echo
        l.startsWith("distortion") -> R.drawable.ic_sweep
        l.startsWith("special") -> R.drawable.ic_spark
        l.startsWith("band tools") -> R.drawable.ic_spectral
        l.startsWith("older tools") -> R.drawable.ic_clock
        l.startsWith("generate") -> R.drawable.ic_wave
        has("compressor") -> R.drawable.ic_compress
        has("limiter") -> R.drawable.ic_to_top
        has("loudness", "normaliz") -> R.drawable.ic_bars
        has("amplif", "leveller", "auto duck") -> R.drawable.ic_speaker
        has("reverb", "echo", "delay") -> R.drawable.ic_echo
        has("equalization", "equaliser", "equalizer", "filter", "bass and treble", "band eq", "tone curve", "high-pass", "low-pass", "notch") -> R.drawable.ic_fx
        has("distortion", "phaser", "wahwah", "tremolo", "vibrato", "chorus", "flanger") -> R.drawable.ic_wave
        has("change pitch") -> R.drawable.ic_music
        has("change speed", "change tempo", "deep stretch", "glide") -> R.drawable.ic_resample
        has("time signature") -> R.drawable.ic_timesig
        l.startsWith("tempo") || has("bpm", "metronome") -> R.drawable.ic_metronome
        has("invert") -> R.drawable.ic_reverse
        has("pop remover", "peak rebuild", "repair", "noise reduction", "noise gate") -> R.drawable.ic_eraser
        has("vocal", "voice") -> R.drawable.ic_mic
        l == "analyzer" -> R.drawable.ic_spectral
        l.startsWith("analyze") || l.startsWith("analyse") -> R.drawable.ic_search
        l.startsWith("delete") || l.startsWith("remove") || l.startsWith("clear") || l.startsWith("revert") -> R.drawable.ic_trash
        l.startsWith("move track to top") -> R.drawable.ic_to_top
        l.startsWith("move track to bottom") -> R.drawable.ic_to_bottom
        l.startsWith("move track up") -> R.drawable.ic_arrow_up
        l.startsWith("move track down") -> R.drawable.ic_arrow_down
        l.startsWith("move track") || l.startsWith("cursor to") || l.startsWith("track start to") -> R.drawable.ic_move
        has("playhead", "cursor", "playback position") -> R.drawable.ic_target
        l.startsWith("rename") -> R.drawable.ic_pencil
        l.startsWith("duplicate") -> R.drawable.ic_duplicate
        l == "copy" -> R.drawable.ic_copy
        l.startsWith("cut") -> R.drawable.ic_cut
        l == "paste" -> R.drawable.ic_paste
        l == "undo" -> R.drawable.ic_undo
        l == "redo" -> R.drawable.ic_redo
        l.startsWith("select all") -> R.drawable.ic_select_all
        l.startsWith("make stereo") || l.startsWith("new stereo") || l.startsWith("2 (stereo)") -> R.drawable.ic_stereo
        l.startsWith("new mono") || l.startsWith("1 (mono)") -> R.drawable.ic_mono
        has("track color", "clip color") -> R.drawable.ic_palette
        has("visualization", "spectral", "spectrogram") -> R.drawable.ic_spectral
        has("vertical rulers") -> R.drawable.ic_ruler
        has("meter", "monitoring", "rms", "clipping") -> R.drawable.ic_bars
        l.startsWith("format") -> R.drawable.ic_file
        l.startsWith("rate") -> R.drawable.ic_clock
        l.startsWith("resample") || l.startsWith("rescan") || l.startsWith("repeat last") || l.startsWith("check for update") -> R.drawable.ic_resample
        l.startsWith("new label") || l.startsWith("add label") || l.startsWith("label") || has("labels") -> R.drawable.ic_tag
        l.startsWith("new...") || l.startsWith("new ") -> R.drawable.ic_file_plus
        l.startsWith("open recent") || l.startsWith("open") -> R.drawable.ic_folder
        l.startsWith("import") || has("import") -> R.drawable.ic_import
        l.startsWith("export") || has("export") -> R.drawable.ic_export
        l.startsWith("save as") -> R.drawable.ic_save_as
        l.startsWith("save") -> R.drawable.ic_save
        l.startsWith("close") -> R.drawable.ic_x
        l.startsWith("exit") -> R.drawable.ic_exit
        l.startsWith("about") -> R.drawable.ic_info
        l.startsWith("performance") -> R.drawable.ic_bars
        l.startsWith("quick setup") || l.startsWith("online handbook") -> R.drawable.ic_book
        l.startsWith("full screen") -> R.drawable.ic_fullscreen
        l.startsWith("workspace") || l.startsWith("edit workspaces") || l.startsWith("create new workspace") || l.startsWith("restore the default layout") -> R.drawable.ic_workspace
        l.startsWith("preferences") || l.startsWith("audio settings") || l.startsWith("clip properties") -> R.drawable.ic_gear
        l.startsWith("track tags") || has("show track tags") -> R.drawable.ic_list
        l.startsWith("show history") -> R.drawable.ic_clock
        l.startsWith("show effects") || l.startsWith("effects") || l.startsWith("track effect chain") -> R.drawable.ic_fx
        l.startsWith("manage plugins") || l.startsWith("find plugins") -> R.drawable.ic_plug
        l.startsWith("split into new") || l.startsWith("split") -> R.drawable.ic_split
        l.startsWith("join") || has("close gap") -> R.drawable.ic_join
        l.startsWith("group") || l.startsWith("ungroup") -> if (l.startsWith("un")) R.drawable.ic_ungroup else R.drawable.ic_layers
        l.startsWith("reverse") -> R.drawable.ic_reverse
        l.startsWith("normalize") || l.startsWith("measure") -> R.drawable.ic_bars
        l.startsWith("silence") -> R.drawable.ic_silence
        l.startsWith("fade in") -> R.drawable.ic_fade_in
        l.startsWith("fade out") -> R.drawable.ic_fade_out
        l.startsWith("reset") || l.startsWith("default preset") || l.startsWith("restore") -> R.drawable.ic_reset
        has("zoom in") -> R.drawable.ic_zi
        has("zoom out") -> R.drawable.ic_zo
        has("zoom to selection") -> R.drawable.ic_zsel
        has("zoom to fit", "zoom default") -> R.drawable.ic_zfit
        l.startsWith("zoom toggle") -> R.drawable.ic_ztog
        l.startsWith("zoom") -> R.drawable.ic_zi
        has("loop") -> R.drawable.ic_loop
        l.startsWith("record") || l.startsWith("lead-in") || l.startsWith("recording") -> R.drawable.ic_mic
        has("input monitoring", "microphone", "mic metering") -> R.drawable.ic_mic
        l.startsWith("playback device") || l.startsWith("host") -> R.drawable.ic_speaker
        l.startsWith("tempo estimate") || l.startsWith("mark sounds") || l.startsWith("regular interval") || l.startsWith("sound") -> R.drawable.ic_search
        l.startsWith("step sequencer") -> R.drawable.ic_music
        has("keypad tones") -> R.drawable.ic_keypad
        l.startsWith("sweep") -> R.drawable.ic_sweep
        l.startsWith("noise...") || l == "noise" -> R.drawable.ic_noise
        has("plucked") -> R.drawable.ic_pluck
        has("click pattern") -> R.drawable.ic_grid
        has("drum") -> R.drawable.ic_drum
        l.startsWith("tone") -> R.drawable.ic_wave
        has("pitch and speed", "stretch") -> R.drawable.ic_resample
        has("gain") -> R.drawable.ic_gain
        has("triplet") -> R.drawable.ic_grid
        l.startsWith("enable") || l.startsWith("show") || l.startsWith("turn on") -> R.drawable.ic_check
        l.startsWith("add ") -> R.drawable.ic_plus
        l.startsWith("selected clip") || l.startsWith("clip") || l.startsWith("region") -> R.drawable.ic_trim
        else -> 0
    }
}

class MBuilder {
    val items = ArrayList<MItem>()

    fun item(label: String, enabled: Boolean = true, checked: Boolean = false, dot: Int = 0, icon: Int = 0, action: () -> Unit) {
        items.add(MItem(label, enabled, checked, action = action, dot = dot, icon = icon))
    }

    fun sub(label: String, enabled: Boolean = true, checked: Boolean = false, build: MBuilder.() -> Unit) {
        val b = MBuilder()
        b.build()
        items.add(MItem(label, enabled = enabled && b.items.isNotEmpty(), checked = checked, arrow = true, children = b.items))
    }

    fun sep() {
        if (items.isNotEmpty() && !items.last().separator) items.add(MItem(separator = true))
    }
}

fun buildMenu(build: MBuilder.() -> Unit): List<MItem> {
    val b = MBuilder()
    b.build()
    return b.items
}

fun List<MItem>.flat(): List<MItem> = flatMap { listOf(it) + (it.children?.flat() ?: emptyList()) }

class DeskMenus(private val ctx: Context) {
    private companion object {
        // Dropdown sizing, in dp (text in sp). Change these to make the menus bigger or smaller.
        const val ROW_H = 30
        const val TEXT_SP = 13f
        const val MIN_W = 180
        const val MAX_W = 300
        const val TOUCH_ROW_H = 44
        const val TOUCH_TEXT_SP = 15f
    }

    private val d = ctx.resources.displayMetrics.density
    private var main: PopupWindow? = null
    private var side: PopupWindow? = null
    private var lastHeight = 0
    private var big = false

    private fun dp(v: Int) = (v * d).toInt()

    fun dismiss() {
        side?.dismiss()
        side = null
        main?.dismiss()
        main = null
    }

    /** Shows a dropdown under the anchor, or above it (for the status bar) when above is true. */
    fun show(anchor: View, items: List<MItem>, above: Boolean = false) {
        dismiss()
        big = false
        // A menu that is taller than the room it has scrolls instead of running off the screen.
        val win = Rect()
        anchor.getWindowVisibleDisplayFrame(win)
        val loc = IntArray(2)
        anchor.getLocationOnScreen(loc)
        val room = if (above) loc[1] - win.top - dp(8) else win.bottom - (loc[1] + anchor.height) - dp(8)
        val pop = popup(items, true, maxOf(room, dp(160)))
        main = pop
        pop.setOnDismissListener {
            side?.dismiss()
            side = null
            if (main === pop) main = null
        }
        if (above) pop.showAsDropDown(anchor, 0, -(anchor.height + lastHeight + dp(2)))
        else pop.showAsDropDown(anchor, 0, dp(2))
        pop.pop(false)
    }

    /**
     * Shows a dropdown with its top left corner at (x, y) inside the anchor view, for a menu that
     * belongs to a spot drawn on a canvas. onGone runs when the menu closes.
     */
    fun showAt(anchor: View, x: Int, y: Int, items: List<MItem>, big: Boolean = false, onGone: () -> Unit) {
        dismiss()
        this.big = big
        // The menu starts at the spot that was tapped. When it would run off the bottom of the screen it slides up to fit,
        // and when it is taller than the whole screen it scrolls.
        val win = Rect()
        anchor.getWindowVisibleDisplayFrame(win)
        val loc = IntArray(2)
        anchor.getLocationOnScreen(loc)
        val margin = dp(8)
        val top = loc[1] + y
        val pop = popup(items, true, win.height() - 2 * margin)
        main = pop
        pop.setOnDismissListener {
            side?.dismiss()
            side = null
            if (main === pop) main = null
            onGone()
        }
        var shift = top + lastHeight - (win.bottom - margin)
        if (shift < 0) shift = 0
        if (top - shift < win.top + margin) shift = top - (win.top + margin)
        pop.showAsDropDown(anchor, x, y - anchor.height - shift)
        pop.pop(false)
    }

    /** Short pop-in for a menu: fades in and grows slightly from its top left corner. */
    private fun PopupWindow.pop(fromSide: Boolean) {
        val v = contentView ?: return
        v.alpha = 0f
        v.scaleX = 0.94f
        v.scaleY = 0.9f
        v.translationX = if (fromSide) -dp(6).toFloat() else 0f
        v.post {
            v.pivotX = 0f
            v.pivotY = 0f
            v.animate().alpha(1f).scaleX(1f).scaleY(1f).translationX(0f)
                .setDuration(140).setInterpolator(android.view.animation.DecelerateInterpolator()).start()
        }
    }

    private fun openSide(row: View, items: List<MItem>) {
        side?.dismiss()
        // The list opens beside its row. When it would run off the bottom of the screen it slides up to fit,
        // and when it is taller than the whole screen it scrolls.
        val win = Rect()
        row.getWindowVisibleDisplayFrame(win)
        val loc = IntArray(2)
        row.getLocationOnScreen(loc)
        val margin = dp(8)
        val pop = popup(items, false, win.height() - 2 * margin)
        pop.isOutsideTouchable = false
        side = pop
        val h = lastHeight
        var shift = loc[1] + h - (win.bottom - margin)
        if (shift < 0) shift = 0
        if (loc[1] - shift < win.top + margin) shift = loc[1] - (win.top + margin)
        pop.showAsDropDown(row, row.width - dp(4), -row.height - dp(3) - shift)
        pop.pop(true)
    }

    private var iconIdx = 0
    private var rowIdx = 0

    private fun popup(items: List<MItem>, focusable: Boolean, maxHeight: Int = ctx.resources.displayMetrics.heightPixels - dp(110)): PopupWindow {
        iconIdx = 0
        rowIdx = 0
        val col = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(3), 0, dp(3))
        }
        // Give the popup the width of its widest row instead of letting it stretch.
        var w = dp(MIN_W)
        // When some rows have a dot or icon, every row keeps that space so the labels line up.
        val real = items.filter { !it.separator }
        val withIcon = real.count { it.dot != 0 || it.icon != 0 || autoIcon(it.label) != 0 }
        val slot = real.any { it.dot != 0 } || withIcon >= 1
        // A check mark only gets its own column on the left when no row has an icon or dot. Otherwise it sits at
        // the right end of its row, so the icons start at the left edge of the menu instead of after an empty column.
        val lead = !slot && real.any { it.checked }
        for (m in items) {
            val r = row(m, slot, lead)
            col.addView(r)
            r.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
            w = maxOf(w, r.measuredWidth)
        }
        w = minOf(w, dp(MAX_W), ctx.resources.displayMetrics.widthPixels - dp(16))
        // A long list (the time formats) scrolls when it is taller than the screen.
        col.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.UNSPECIFIED)
        val maxH = maxHeight
        val tall = col.measuredHeight > maxH
        lastHeight = if (tall) maxH else col.measuredHeight
        val content: View = if (tall) ScrollView(ctx).apply { addView(col) } else col
        val pop = PopupWindow(content, w, if (tall) maxH else WRAP)
        pop.setBackgroundDrawable(GradientDrawable().apply {
            setColor(C.PANEL)
            setStroke(dp(1), C.LINE)
            cornerRadius = dp(6).toFloat()
        })
        pop.elevation = dp(8).toFloat()
        pop.isOutsideTouchable = true
        pop.isFocusable = focusable
        pop.animationStyle = R.style.PopExitAnim
        return pop
    }

    /** The check mark of a ticked row. It pops in a moment after the menu opens. */
    private fun checkMark(m: MItem, ts: Float, on: Boolean, color: Int) = TextView(ctx).apply {
        text = if (m.checked) "✓" else ""
        textSize = ts
        setTextColor(if (m.checked && on) C.ACC else color)
        gravity = Gravity.CENTER
        if (m.checked) {
            scaleX = 0f
            scaleY = 0f
            post {
                animate().scaleX(1f).scaleY(1f).setStartDelay(120).setDuration(240)
                    .setInterpolator(android.view.animation.OvershootInterpolator(3f)).start()
            }
        }
    }

    private fun row(m: MItem, slot: Boolean, lead: Boolean): View {
        val ts = (if (big) TOUCH_TEXT_SP else TEXT_SP) * C.textScale
        if (m.separator) {
            return View(ctx).apply {
                setBackgroundColor(C.LINE)
                layoutParams = LinearLayout.LayoutParams(MATCH, 1).apply { setMargins(0, dp(3), 0, dp(3)) }
            }
        }
        val on = m.enabled
        val ic = if (m.icon != 0) m.icon else autoIcon(m.label)
        val color = if (on) C.TEXT else C.m(0xFF5F6779.toInt())
        val dim = if (on) C.DIM else C.m(0xFF4A5163.toInt())
        val r = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), 0, dp(12), 0)
            layoutParams = LinearLayout.LayoutParams(MATCH, dp(((if (big) TOUCH_ROW_H else ROW_H) * C.textScale).toInt()))
        }
        if (lead) r.addView(checkMark(m, ts, on, color), LinearLayout.LayoutParams(dp(16), WRAP))
        if (slot) {
            val box = FrameLayout(ctx)
            if (m.dot != 0) {
                box.addView(View(ctx).apply {
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(m.dot)
                    }
                }, FrameLayout.LayoutParams(dp(12), dp(12), Gravity.CENTER))
            } else if (ic != 0) {
                val iv = ImageView(ctx).apply {
                    setImageResource(ic)
                    setColorFilter(if (on && isDanger(m.label)) DANGER else if (on) C.ACC else color)
                    // Icons pop in one after another when the menu opens.
                    scaleX = 0f
                    scaleY = 0f
                }
                val delay = 60L + (iconIdx++) * 22L
                iv.post {
                    iv.animate().scaleX(1f).scaleY(1f).setStartDelay(delay).setDuration(260)
                        .setInterpolator(android.view.animation.OvershootInterpolator(2.6f)).start()
                }
                box.addView(iv, FrameLayout.LayoutParams(dp(16), dp(16), Gravity.CENTER))
            }
            r.addView(box, LinearLayout.LayoutParams(dp(20), WRAP))
        }
        r.addView(
            TextView(ctx).apply {
                text = m.label
                textSize = ts
                setTextColor(color)
                setSingleLine()
                ellipsize = TextUtils.TruncateAt.END
            },
            LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = if (slot || lead) dp(8) else 0 }
        )
        // With icons, the check mark closes the row.
        if (m.checked && slot) r.addView(checkMark(m, ts, on, color), LinearLayout.LayoutParams(dp(16), WRAP).apply { marginStart = dp(8) })
        if (m.arrow) {
            r.addView(
                TextView(ctx).apply {
                    text = "›"
                    textSize = 16f
                    setTextColor(dim)
                },
                LinearLayout.LayoutParams(WRAP, WRAP).apply { marginStart = dp(10) }
            )
        }
        // Rows slide in one after another, so a menu opens with a small cascade.
        val rowDelay = minOf(rowIdx++, 14) * 18L
        r.alpha = 0f
        r.translationX = -dp(10).toFloat()
        r.post {
            r.animate().alpha(1f).translationX(0f).setStartDelay(rowDelay).setDuration(190)
                .setInterpolator(android.view.animation.DecelerateInterpolator(1.6f)).start()
        }
        if (on) {
            r.background = RippleDrawable(ColorStateList.valueOf(if (C.light) 0x18000000 else 0x22FFFFFF), null, ColorDrawable(Color.WHITE))
            r.setOnTouchListener { v, e ->
                when (e.actionMasked) {
                    android.view.MotionEvent.ACTION_DOWN -> v.animate().scaleX(0.97f).scaleY(0.97f).setDuration(70).start()
                    android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL ->
                        v.animate().scaleX(1f).scaleY(1f).setDuration(140).setInterpolator(android.view.animation.OvershootInterpolator(2.5f)).start()
                }
                false
            }
            val kids = m.children
            if (kids != null) {
                r.setOnClickListener { openSide(r, kids) }
            } else {
                r.setOnClickListener {
                    dismiss()
                    m.action?.invoke()
                }
            }
        }
        return r
    }
}
