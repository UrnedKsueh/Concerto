package com.concerto.app

import android.app.Activity
import android.app.Dialog
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.ScrollView
import android.widget.TextView

/**
 * Preferences: a page list on the left, the page on the right, and
 * Reset preferences, OK and Cancel at the bottom. Cancel puts back every value as it was.
 */
class PreferencesDialog(
    private val act: Activity,
    private val prefs: Prefs,
    private val fullscreen: Boolean,
    private val onApply: () -> Unit,
    private val onFullscreenFix: (Dialog) -> Unit
) {
    private val d = act.resources.displayMetrics.density
    private fun dp(v: Int) = (v * d).toInt()
    private val before = prefs.snapshot()
    private lateinit var dlg: Dialog
    private lateinit var content: LinearLayout
    private lateinit var scroll: ScrollView
    private val navRows = ArrayList<TextView>()
    /** Things that repaint when the accent color changes (radio dots, picture borders). */
    private val accentListeners = ArrayList<() -> Unit>()
    private val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
    private var current = 0

    private val pages: List<Pair<String, () -> Unit>> = listOf(
        "General" to { general() },
        "Appearance" to { appearance() },
        "Audio settings" to { audioSettings() },
        "Audio editing" to { audioEditing() },
        "Playback/Recording" to { playback() },
        "Spectral display" to { spectral() },
        "Music" to { music() },
        "Export" to { export() },
        "Plugins" to { plugins() }
    )

    private val accent get() = Prefs.ACCENTS[prefs.accent.coerceIn(0, 6)]

    fun show(startPage: Int = 0) {
        dlg = Dialog(act)
        dlg.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
        val w = act.resources.displayMetrics.widthPixels
        val h = act.resources.displayMetrics.heightPixels
        val tablet = w >= dp(700)

        isTablet = tablet
        dlg.setContentView(buildCard(tablet))
        dlg.setOnCancelListener { prefs.restore(before); onApply() }
        dlg.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout(
                if (tablet) minOf(dp(900), w - dp(48)) else ViewGroup.LayoutParams.MATCH_PARENT,
                if (tablet) minOf(dp(640), h - dp(48)) else ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        open(startPage)
        dlg.show()
        if (fullscreen) onFullscreenFix(dlg)
        // The dialog springs open from slightly smaller, with its page content cascading in.
        dlg.window?.decorView?.let { v ->
            v.alpha = 0f
            v.scaleX = 0.92f
            v.scaleY = 0.92f
            v.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(260)
                .setInterpolator(android.view.animation.OvershootInterpolator(1.4f)).start()
        }
    }

    private var isTablet = false

    private fun buildCard(tablet: Boolean): View {
        navRows.clear()
        val nav = LinearLayout(act).apply {
            orientation = if (tablet) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
            setBackgroundColor(C.m(0xFF262C38.toInt()))
        }
        pages.forEachIndexed { i, p ->
            val r = TextView(act).apply {
                text = p.first
                textSize = 14f
                setTextColor(C.TEXT)
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(16), 0, dp(16), 0)
                setOnClickListener { if (i != current) open(i) }
            }
            navRows.add(r)
            nav.addView(r, LinearLayout.LayoutParams(if (tablet) ViewGroup.LayoutParams.MATCH_PARENT else ViewGroup.LayoutParams.WRAP_CONTENT, dp(if (tablet) 44 else 40)))
        }
        content = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(16), dp(24), dp(24))
        }
        scroll = ScrollView(act).apply { addView(content) }

        val body = LinearLayout(act).apply {
            orientation = if (tablet) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            if (tablet) {
                addView(ScrollView(act).apply { addView(nav) }, LinearLayout.LayoutParams(dp(210), ViewGroup.LayoutParams.MATCH_PARENT))
            } else {
                addView(android.widget.HorizontalScrollView(act).apply {
                    isHorizontalScrollBarEnabled = false
                    addView(nav)
                }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(40)))
            }
            addView(scroll, LinearLayout.LayoutParams(
                if (tablet) 0 else ViewGroup.LayoutParams.MATCH_PARENT,
                if (tablet) ViewGroup.LayoutParams.MATCH_PARENT else 0,
                1f
            ))
        }

        val footer = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(C.m(0xFF2B323F.toInt()))
            setPadding(dp(16), dp(10), dp(16), dp(10))
            addView(btn("Reset preferences", C.m(0xFF3B4352.toInt())) {
                prefs.reset()
                applyNow()
            })
            addView(View(act), LinearLayout.LayoutParams(0, 1, 1f))
            addView(btn("OK", accent) {
                onApply()
                dlg.dismiss()
            })
            addView(btn("Cancel", C.m(0xFF3B4352.toInt())) {
                prefs.restore(before)
                onApply()
                dlg.dismiss()
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(12) })
        }

        val card = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(C.m(0xFF20252E.toInt()))
            addView(body, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
            addView(footer)
        }
        return card
    }

    /** Applies the theme to the app behind the dialog right away and repaints the dialog itself. */
    private fun applyNow() {
        onApply()
        dlg.setContentView(buildCard(isTablet))
        open(current, false)
    }

    private fun open(i: Int, animate: Boolean = true) {
        current = i
        accentListeners.clear()
        navRows.forEachIndexed { k, r ->
            r.setBackgroundColor(if (k == i) C.m(0xFF343B4A.toInt()) else Color.TRANSPARENT)
            r.setTypeface(null, if (k == i) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL)
        }
        content.removeAllViews()
        pages[i].second()
        scroll.scrollTo(0, 0)
        if (animate) {
            // Each section of the page slides up and fades in, one after another.
            for (k in 0 until content.childCount) {
                val v = content.getChildAt(k)
                v.alpha = 0f
                v.translationY = dp(14).toFloat()
                v.animate().alpha(1f).translationY(0f).setStartDelay(minOf(k, 14) * 24L + 40L).setDuration(240)
                    .setInterpolator(android.view.animation.DecelerateInterpolator(1.6f)).start()
            }
            navRows.getOrNull(i)?.let { r ->
                r.translationX = -dp(8).toFloat()
                r.animate().translationX(0f).setDuration(220).setInterpolator(android.view.animation.OvershootInterpolator(2f)).start()
            }
        }
    }

    // ---- small widgets ----
    private fun btn(label: String, fill: Int, onClick: () -> Unit) = TextView(act).apply {
        text = label
        textSize = 14f
        setTextColor(C.onFill(fill))
        gravity = Gravity.CENTER
        setPadding(dp(20), dp(10), dp(20), dp(10))
        background = GradientDrawable().apply { setColor(fill); cornerRadius = dp(4).toFloat() }
        setOnClickListener { onClick() }
    }

    private fun add(v: View, top: Int = 0) {
        content.addView(v, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(top) })
    }

    private fun addFull(v: View, top: Int = 0) {
        content.addView(v, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(top) })
    }

    private fun header(t: String) {
        addFull(TextView(act).apply {
            text = t
            textSize = 15f
            setTextColor(C.TEXT)
            setTypeface(null, android.graphics.Typeface.BOLD)
        }, 14)
    }

    private fun label(t: String, top: Int = 12) = add(TextView(act).apply {
        text = t
        textSize = 13f
        setTextColor(C.TEXT)
    }, top)

    private fun note(t: String, top: Int = 8) = addFull(TextView(act).apply {
        text = t
        textSize = 12f
        setTextColor(C.DIM)
    }, top)

    private fun line() {
        val v = View(act).apply { setBackgroundColor(C.m(0xFF343B4A.toInt())) }
        content.addView(v, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1).apply { topMargin = dp(16) })
    }

    private fun check(t: String, on: Boolean, top: Int = 12, set: (Boolean) -> Unit) {
        val box = TextView(act).apply {
            textSize = 15f
            gravity = Gravity.CENTER
            setTextColor(C.TEXT)
        }
        fun paint(v: Boolean) {
            box.text = if (v) "✓" else ""
            box.background = GradientDrawable().apply {
                setColor(if (v) C.m(0xFF4A5163.toInt()) else C.m(0xFF3B4352.toInt()))
                cornerRadius = dp(3).toFloat()
            }
        }
        var state = on
        paint(state)
        val row = LinearLayout(act).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(box, LinearLayout.LayoutParams(dp(24), dp(24)))
            addView(TextView(act).apply {
                text = t
                textSize = 13f
                setTextColor(C.TEXT)
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(10) })
            setOnClickListener {
                state = !state
                paint(state)
                set(state)
            }
        }
        add(row, top)
    }

    private fun radio(options: List<String>, selected: Int, top: Int = 10, set: (Int) -> Unit) {
        val dots = ArrayList<RadioDot>()
        var sel = selected
        fun paint() {
            dots.forEachIndexed { i, v ->
                v.accent = accent
                v.on = i == sel
            }
        }
        val col = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        options.forEachIndexed { i, o ->
            val dot = RadioDot(act)
            dots.add(dot)
            val row = LinearLayout(act).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(6), 0, dp(6))
                addView(dot, LinearLayout.LayoutParams(dp(20), dp(20)))
                addView(TextView(act).apply {
                    text = o
                    textSize = 13f
                    setTextColor(C.TEXT)
                }, LinearLayout.LayoutParams(WRAP, WRAP).apply { marginStart = dp(10) })
                setOnClickListener {
                    sel = i
                    paint()
                    set(i)
                }
            }
            col.addView(row)
        }
        paint()
        accentListeners.add { paint() }
        add(col, top)
    }

    /** Room for the page body: the dialog width minus the page list (tablet) and the padding. */
    private fun contentW(): Int {
        val w = act.resources.displayMetrics.widthPixels
        return if (w >= dp(700)) minOf(dp(900), w - dp(48)) - dp(210) - dp(48) else w - dp(48)
    }

    /**
     * Cards side by side, each a picture with a radio and a label under it. Tapping either one picks it.
     * [set] returns false to refuse the pick (the old one stays selected).
     */
    private fun previewChoice(
        labels: List<String>, selected: Int, maxWDp: Int, aspect: Float, top: Int = 10,
        art: (Int, Canvas, Float, Float) -> Unit,
        set: (Int) -> Boolean
    ) {
        val gap = dp(14)
        val cardW = minOf(dp(maxWDp), (contentW() - gap * (labels.size - 1)) / labels.size)
        val cards = ArrayList<PreviewView>()
        val dots = ArrayList<RadioDot>()
        var sel = selected
        fun paint() {
            cards.forEachIndexed { i, v ->
                v.ring = accent
                v.picked = i == sel
            }
            dots.forEachIndexed { i, v ->
                v.accent = accent
                v.on = i == sel
            }
        }
        val row = LinearLayout(act)
        labels.forEachIndexed { i, name ->
            val card = PreviewView(act, aspect) { c, w, h -> art(i, c, w, h) }
            val dot = RadioDot(act)
            cards.add(card)
            dots.add(dot)
            val under = LinearLayout(act).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(dot, LinearLayout.LayoutParams(dp(20), dp(20)))
                addView(TextView(act).apply {
                    text = name
                    textSize = 13f
                    setTextColor(C.TEXT)
                }, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = dp(8) })
            }
            val col = LinearLayout(act).apply {
                orientation = LinearLayout.VERTICAL
                addView(card, LinearLayout.LayoutParams(cardW, WRAP))
                addView(under, LinearLayout.LayoutParams(cardW, WRAP).apply { topMargin = dp(8) })
                setOnClickListener {
                    if (set(i)) {
                        sel = i
                        paint()
                    }
                }
            }
            row.addView(col, LinearLayout.LayoutParams(WRAP, WRAP).apply { if (i > 0) marginStart = gap })
        }
        paint()
        accentListeners.add { paint() }
        add(row, top)
    }

    /** A drop down button. Shows a popup menu of the options. */
    private fun fieldBg(fill: Int, stroke: Int) = GradientDrawable().apply {
        setColor(fill)
        cornerRadius = dp(6).toFloat()
        setStroke(dp(1), stroke)
    }

    /**
     * A drop-down box. With a single option there is nothing to choose, so it is drawn as a plain read-only
     * field (no arrow, dimmer) instead of a menu that opens onto the next setting. With several options it opens
     * a list as wide as the box, in the same panel colors as the rest of the dialog, with the current one marked.
     */
    private fun dropdown(options: List<String>, selected: String, top: Int = 6, width: Int = 220, set: (String) -> Unit) {
        val lp = LinearLayout.LayoutParams(dp(width), dp(38)).apply { topMargin = dp(top) }
        if (options.size <= 1) {
            content.addView(TextView(act).apply {
                text = selected
                textSize = 13f
                setTextColor(C.DIM)
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(12), 0, dp(12), 0)
                background = fieldBg(C.m(0xFF2A303C.toInt()), C.LINE)
            }, lp)
            return
        }
        var current = selected
        val value = TextView(act).apply {
            text = selected
            textSize = 13f
            setTextColor(C.TEXT)
            setSingleLine()
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        val arrow = TextView(act).apply {
            text = "\u25BE"
            textSize = 13f
            setTextColor(C.DIM)
        }
        val b = LinearLayout(act).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), 0, dp(12), 0)
            background = fieldBg(C.m(0xFF3B4352.toInt()), C.LINE)
            addView(value, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(arrow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(8) })
        }
        b.setOnClickListener {
            val col = LinearLayout(act).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(4), dp(4), dp(4), dp(4))
            }
            var pop: PopupWindow? = null
            for (o in options) {
                val on = o == current
                col.addView(TextView(act).apply {
                    text = o
                    textSize = 13f
                    setTextColor(if (on) C.onFill(C.ACC) else C.TEXT)
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(10), 0, dp(10), 0)
                    background = if (on) GradientDrawable().apply { setColor(C.ACC); cornerRadius = dp(4).toFloat() }
                    else StateListDrawable().apply {
                        addState(intArrayOf(android.R.attr.state_pressed), GradientDrawable().apply { setColor(C.LINE); cornerRadius = dp(4).toFloat() })
                        addState(intArrayOf(), ColorDrawable(Color.TRANSPARENT))
                    }
                    setOnClickListener {
                        current = o
                        value.text = o
                        set(o)
                        pop?.dismiss()
                    }
                }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(40)))
            }
            val tall = options.size > 6
            val content2: View = if (tall) ScrollView(act).apply { addView(col) } else col
            val w = maxOf(b.width, dp(120))
            pop = PopupWindow(content2, w, if (tall) dp(6 * 40 + 8) else ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                setBackgroundDrawable(fieldBg(C.PANEL, C.LINE))
                animationStyle = R.style.PopAnim
                elevation = dp(8).toFloat()
                isOutsideTouchable = true
                isFocusable = true
                showAsDropDown(b, 0, dp(4))
            }
            // The list drops open and its rows cascade in.
            col.alpha = 0f
            col.scaleY = 0.85f
            col.pivotY = 0f
            col.post { col.animate().alpha(1f).scaleY(1f).setDuration(180).setInterpolator(android.view.animation.DecelerateInterpolator(1.5f)).start() }
            for (k in 0 until col.childCount) {
                val rv = col.getChildAt(k)
                rv.alpha = 0f
                rv.translationX = -dp(8).toFloat()
                rv.post { rv.animate().alpha(1f).translationX(0f).setStartDelay(k * 22L + 30L).setDuration(190).start() }
            }
        }
        content.addView(b, lp)
    }

    /** A number box with the unit after it, clamped to a range. */
    private fun number(value: Int, unit: String, min: Int, max: Int, top: Int = 6, set: (Int) -> Unit) {
        val e = EditText(act).apply {
            setText(value.toString())
            textSize = 13f
            setTextColor(C.TEXT)
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_SIGNED
            setSingleLine()
            setPadding(dp(10), 0, dp(10), 0)
            background = GradientDrawable().apply { setColor(C.m(0xFF3B4352.toInt())); cornerRadius = dp(3).toFloat() }
        }
        e.setOnFocusChangeListener { _, f ->
            if (!f) {
                val v = (e.text.toString().toIntOrNull() ?: value).coerceIn(min, max)
                e.setText(v.toString())
                set(v)
            }
        }
        e.setOnEditorActionListener { _, _, _ ->
            e.clearFocus()
            false
        }
        val row = LinearLayout(act).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(e, LinearLayout.LayoutParams(dp(90), dp(38)))
            addView(TextView(act).apply {
                text = unit
                textSize = 13f
                setTextColor(C.DIM)
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(8) })
        }
        add(row, top)
    }

    // ---- pages ----
    private fun general() {
        label("Language", 4)
        dropdown(listOf("System default"), "System default") {}
        label("Number format")
        dropdown(listOf("System (English)"), "System (English)") {}
        note("Example: 1,000,000.99")
        line()
        header("Automatic update check")
        check("Look for a newer version of Concerto", prefs.updateCheck) { prefs.updateCheck = it }
        note("Concerto has no update server yet, so this has no effect for now.")
        line()
        header("Automatic crash reports")
        check("Send crash reports", prefs.crashReports) { prefs.crashReports = it }
        note("Concerto does not send anything over the network. The choice is stored for later.")
        line()
        header("Usage info")
        check("Send anonymous usage info", prefs.usageInfo) { prefs.usageInfo = it }
        line()
        header("Temporary files location")
        note("Where Concerto keeps work that has not been saved yet", 6)
        label("Free space")
        val free = try {
            val f = android.os.StatFs(act.filesDir.absolutePath)
            val gb = f.availableBytes / 1_073_741_824.0
            if (gb >= 1) String.format(java.util.Locale.US, "%.1f GB", gb) else (f.availableBytes / 1_048_576).toString() + " MB"
        } catch (e: Exception) {
            "Unknown"
        }
        add(TextView(act).apply {
            text = free
            textSize = 13f
            setTextColor(C.TEXT)
            setTypeface(null, android.graphics.Typeface.BOLD)
        }, 4)
        line()
        header("Extra codecs")
        note("Concerto decodes MP3, M4A, OGG and FLAC with Android’s own codecs, so no extra library is needed.", 6)
    }

    private fun appearance() {
        header("Theme")
        previewChoice(
            listOf("Light", "Dark"), prefs.theme, 130, 1.7f,
            art = { i, c, w, h -> PrefArt.theme(c, w, h, i == 1, accent) },
            set = { i ->
                prefs.theme = i
                dlg.window?.decorView?.post { applyNow() }
                true
            }
        )
        check("Follow system theme", prefs.followSystemTheme, 8) {
            prefs.followSystemTheme = it
            dlg.window?.decorView?.post { applyNow() }
        }
        check("Enable high-contrast", prefs.highContrast, 8) {
            prefs.highContrast = it
            dlg.window?.decorView?.post { applyNow() }
        }
        label("Accent color", 14)
        val dots = LinearLayout(act)
        val views = ArrayList<View>()
        fun paint() {
            views.forEachIndexed { i, v ->
                v.background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Prefs.ACCENTS[i])
                    if (i == prefs.accent) setStroke(dp(2), C.TEXT)
                }
            }
        }
        Prefs.ACCENTS.forEachIndexed { i, _ ->
            val v = View(act).apply {
                setOnClickListener {
                    prefs.accent = i
                    paint()
                    accentListeners.forEach { it() }
                }
            }
            views.add(v)
            dots.addView(v, LinearLayout.LayoutParams(dp(30), dp(30)).apply { marginEnd = dp(12) })
        }
        paint()
        add(dots, 8)
        line()
        header("Clip style")
        previewChoice(
            listOf("Colorful", "Soft"), if (prefs.clipColorful) 0 else 1, 220, 2.3f,
            art = { i, c, w, h -> PrefArt.clipStyle(c, w, h, i == 0) },
            set = { i ->
                prefs.clipColorful = i == 0
                true
            }
        )
        line()
        header("Appearance")
        label("Font face", 8)
        val fontNote = TextView(act).apply {
            textSize = 12f
            setTextColor(C.DIM)
        }
        fun fontNoteText() {
            fontNote.text = if (prefs.fontFace != AppFont.face) "Close and reopen Concerto to switch to " + prefs.fontFace + "."
            else "Applies the next time Concerto starts. The choices are the fonts built into Android."
        }
        dropdown(AppFont.FACES, prefs.fontFace, 6, 220) { pick ->
            prefs.fontFace = pick
            fontNoteText()
        }
        fontNoteText()
        addFull(fontNote, 6)
        label("Body text size")
        number(prefs.bodyTextSize, "pt", 8, 24) { prefs.bodyTextSize = it }
    }

    private fun audioSettings() {
        header("Inputs and outputs")
        label("Host", 8)
        dropdown(listOf("Android AudioTrack"), "Android AudioTrack") {}
        label("Playback device")
        val outs = AudioDevices.outputs(act)
        dropdown(listOf("System default") + outs.map { AudioDevices.label(it) }, AudioDevices.outLabel(), 6, 340) { pick ->
            AudioDevices.selectOut(act, outs.firstOrNull { AudioDevices.label(it) == pick })
        }
        label("Recording device")
        val ins = AudioDevices.inputs(act)
        dropdown(listOf("System default") + ins.map { AudioDevices.label(it) }, AudioDevices.inLabel(), 6, 340) { pick ->
            AudioDevices.selectIn(act, ins.firstOrNull { AudioDevices.label(it) == pick })
        }
        label("Recording channels")
        val chs = listOf("1 (Mono) Recording channel", "2 (Stereo) Recording channels")
        dropdown(chs, if (prefs.recMono) chs[0] else chs[1], 6, 280) { prefs.recMono = it == chs[0] }
        note("Stereo is used when the microphone or input device supports it. Otherwise Concerto records mono.")
        label("Input type")
        dropdown(MicInput.NAMES, MicInput.NAMES[prefs.inputType.coerceIn(0, 2)], 6, 300) { pick ->
            prefs.inputType = MicInput.NAMES.indexOf(pick).coerceAtLeast(0)
        }
        note(
            if (MicInput.rawSupported(act)) "Raw asks the phone for the microphone with nothing done to it. Use it for music and instruments. Voice and Standard let the phone tidy the sound."
            else "This phone does not report a raw microphone, so Raw uses the Voice source instead."
        )
        val maxCh = AudioDevices.maxChannels(AudioDevices.inp)
        if (maxCh > 2) {
            label("Input channel on this interface")
            val opts = listOf("Default inputs") + (1..minOf(maxCh, 16)).map { "Input $it" }
            dropdown(opts, opts[prefs.inChannel.coerceIn(0, opts.size - 1)], 6, 240) { prefs.inChannel = opts.indexOf(it).coerceAtLeast(0) }
            note("Mono records the input you pick. Stereo records it and the next one.")
        }
        if (AudioDevices.isBluetoothMic(AudioDevices.inp)) {
            note("A Bluetooth microphone is made for phone calls, so the sound is thin. For music, use the built-in mic or a wired or USB mic.")
        }
        line()
        header("Sample rate")
        label("Default sample rate", 8)
        val rateNote = TextView(act).apply {
            textSize = 12f
            setTextColor(C.DIM)
        }
        fun rateNoteText() {
            rateNote.text = if (prefs.sampleRate != SR) "Close and reopen Concerto to switch to " + prefs.sampleRate + " Hz. Until then it keeps running at " + SR + " Hz."
            else "Applies the next time Concerto starts. Projects saved at another rate are converted when you open them."
        }
        dropdown(ENGINE_RATES.map { it.toString() + " Hz" }, prefs.sampleRate.toString() + " Hz", 6, 220) { pick ->
            prefs.sampleRate = pick.removeSuffix(" Hz").toIntOrNull() ?: 44100
            rateNoteText()
        }
        rateNoteText()
        addFull(rateNote, 6)
        val nativeRate = AudioDevices.nativeEngineRate(act)
        if (prefs.sampleRate != nativeRate) {
            note("This phone's audio hardware runs at " + nativeRate + " Hz. Choosing " + nativeRate + " Hz avoids a conversion and lowers latency.", 4)
        }
        label("Default sample format")
        dropdown(TrackOpts.FORMAT_NAMES, TrackOpts.FORMAT_NAMES[prefs.defaultFormat], 6, 220) { prefs.defaultFormat = TrackOpts.FORMAT_NAMES.indexOf(it).coerceAtLeast(0) }
        note("The sample format a new track starts with. Audio is always edited as 32-bit float, and Export suggests a format that does not go beyond your tracks.")
        line()
        header("Buffer and latency")
        label("Buffer length", 8)
        number(prefs.bufferMs, "ms", 20, 1000) { prefs.bufferMs = it }
        label("Low latency playback")
        val lows = listOf("Off", "Only while recording", "Always")
        dropdown(lows, lows[prefs.lowLatency.coerceIn(0, 2)], 6, 240) { prefs.lowLatency = lows.indexOf(it).coerceAtLeast(0) }
        note("Asks Android for its fastest output path. It lowers the delay you hear while recording, and it uses a little more battery. The phone may not grant it.")
        label("Latency compensation")
        number(prefs.latencyMs, "ms", -1000, 1000) { prefs.latencyMs = it }
        note("A negative number moves each take earlier. Measure latency finds the number for this phone and the devices you are using.")
        add(btn("Measure latency...", C.m(0xFF3B4352.toInt())) { showLatencyTest(act, prefs) { open(current, false) } }, 10)
        line()
        header("While recording")
        check("Keep the screen on", prefs.keepAwakeRec) { prefs.keepAwakeRec = it }
        check("Keep recording when the screen turns off or another app is in front", prefs.bgRecording) { prefs.bgRecording = it }
        note("Android needs a notification to allow this, so Concerto shows one while it records. Tap it to come back and stop.")
        line()
        header("Meter dB range")
        label("dB range", 8)
        val opts = listOf("-36 dB (PCM range of 6 bit samples)", "-48 dB (PCM range of 8 bit samples)", "-60 dB (PCM range of 10 bit samples)", "-84 dB (PCM range of 14 bit samples)", "-96 dB (PCM range of 16 bit samples)")
        val vals = listOf(36, 48, 60, 84, 96)
        val cur = opts[vals.indexOf(prefs.meterDb).let { if (it < 0) 2 else it }]
        dropdown(opts, cur, 6, 340) { prefs.meterDb = vals[opts.indexOf(it)] }
    }

    private fun audioEditing() {
        header("Effect behavior")
        check("With nothing selected, apply effects to the whole project", prefs.applyAllWhenNoSel, 10) { prefs.applyAllWhenNoSel = it }
        line()
        header("What happens to the audio after a deleted section")
        previewChoice(
            listOf("Leave gap", "Close gap (ripple)"), if (prefs.closeGapOnDelete) 1 else 0, 220, 1.8f,
            art = { i, c, w, h -> PrefArt.deleteGap(c, w, h, i == 1) },
            set = { i ->
                prefs.closeGapOnDelete = i == 1
                true
            }
        )
        line()
        header("Choose behavior when pasting audio")
        previewChoice(
            listOf("Paste overlaps other clips", "Paste pushes other clips"), if (prefs.pastePushes) 1 else 0, 220, 1.8f,
            art = { i, c, w, h -> PrefArt.paste(c, w, h, i == 1) },
            set = { i ->
                prefs.pastePushes = i == 1
                true
            }
        )
        line()
        header("Asymmetric stereo heights")
        val stereo = StereoPreview(act) { prefs.clipColorful }
        stereo.live = prefs.asymStereo
        content.addView(stereo, LinearLayout.LayoutParams(minOf(dp(240), contentW()), WRAP).apply { topMargin = dp(10) })
        label("Dragging the line between stereo channels can resize them:", 12)
        check("Enable asymmetric stereo heights", prefs.asymStereo, 8) {
            prefs.asymStereo = it
            stereo.live = it
        }
        note("Concerto's timeline does not use this yet. The picture is a preview, and with the box ticked you can drag the line between its channels.")
        line()
        header("Mono & stereo conversion")
        check("Always convert to mono without prompt", prefs.alwaysMono, 10) { prefs.alwaysMono = it }
        line()
        header("Zoom toggle (magnifying glass)")
        note("A top bar button that flips between two saved zoom levels.", 6)
        label("Zoom state 1:")
        dropdown(ZOOM_STATES, prefs.zoomState1.let { if (it in ZOOM_STATES) it else ZOOM_STATES[0] }, 6, 260) { prefs.zoomState1 = it }
        label("Zoom state 2:")
        dropdown(ZOOM_STATES, prefs.zoomState2.let { if (it in ZOOM_STATES) it else ZOOM_STATES[1] }, 6, 260) { prefs.zoomState2 = it }
    }

    private fun playback() {
        header("Playback performance")
        label("Playback quality", 8)
        val q = listOf("Low quality", "Medium quality", "High quality", "Best quality")
        dropdown(q, q[prefs.quality.coerceIn(0, 3)]) { prefs.quality = q.indexOf(it) }
        label("Dithering")
        val dt = listOf("None", "Rectangle", "Triangle", "Shaped")
        dropdown(dt, dt[prefs.dither.coerceIn(0, 3)]) { prefs.dither = dt.indexOf(it) }
        line()
        header("Follow the playhead while playing")
        label("Short skip", 8)
        number(prefs.shortSkip, "seconds", 1, 600) { prefs.shortSkip = it }
        label("Long skip")
        number(prefs.longSkip, "seconds", 1, 600) { prefs.longSkip = it }
        line()
        header("Recording behavior")
        check("Input monitoring (hear the mic live while recording)", prefs.inputMonitor, 10) { prefs.inputMonitor = it }
        note("Use headphones. You hear the selected track\u2019s live effects, but the take is recorded dry. The delay depends on the phone. For no delay at all, use a USB interface with direct monitoring.", 2)
        check("Show mic metering when not recording", prefs.micMeter) { prefs.micMeter = it }
        line()
        header("Countdown before recording")
        label("Countdown before recording starts", 8)
        number(prefs.leadInSec, "seconds", 0, 30) { prefs.leadInSec = it }
        note("0 starts recording the moment you tap record. Set a number of seconds if you want time to get ready.")
        label("Crossfade")
        number(prefs.crossfadeMs, "ms", 0, 1000) { prefs.crossfadeMs = it }
    }

    private fun spectral() {
        header("Selection")
        check("Enable spectral selection", prefs.spectralSel, 10) { prefs.spectralSel = it }
        line()
        header("Scale")
        label("Scale", 8)
        dropdown(listOf("Linear", "Logarithmic", "Mel", "Bark", "ERB", "Period"), prefs.specScale, 6, 200) { prefs.specScale = it }
        label("Max frequency")
        number(prefs.specMaxHz, "Hz", 1000, 96000) { prefs.specMaxHz = it }
        label("Min frequency")
        number(prefs.specMinHz, "Hz", 0, 20000) { prefs.specMinHz = it }
        line()
        header("Colors")
        label("Gain", 8)
        number(prefs.specGain, "dB", 0, 60) { prefs.specGain = it }
        label("Range")
        number(prefs.specRange, "dB", 20, 120) { prefs.specRange = it }
        label("High boost")
        number(prefs.specBoost, "dB/dec", 0, 40) { prefs.specBoost = it }
        label("Scheme")
        dropdown(listOf("Ember", "Rainbow", "Grayscale", "Inverse grayscale"), prefs.specScheme, 6, 200) { prefs.specScheme = it }
        line()
        header("Algorithm")
        label("Algorithm", 8)
        dropdown(listOf("Frequencies", "Reassignment", "Pitch"), prefs.specAlgo, 6, 240) { prefs.specAlgo = it }
        label("Window size")
        dropdown(listOf("256", "512", "1024", "2048", "4096", "8192", "16384", "32768"), prefs.specWindow, 6, 240) { prefs.specWindow = it }
        label("Window type")
        dropdown(listOf("Hann", "Hamming", "Blackman", "Rectangular"), prefs.specWinType, 6, 240) { prefs.specWinType = it }
        label("Zero padding factor")
        dropdown(listOf("1", "2", "4", "8", "16"), prefs.specPad, 6, 120) { prefs.specPad = it }
    }

    private fun music() {
        header("Music imports")
        label("Detect tempo in imported files:", 12)
        radio(listOf("Always", "Depending on workspace", "Never"), prefs.detectTempo, 6) { prefs.detectTempo = it }
        val sub = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        content.addView(sub, LinearLayout.LayoutParams(WRAP, WRAP).apply { marginStart = dp(30) })
        fun subCheck(t: String, on: Boolean, set: (Boolean) -> Unit) {
            // check() adds to the page, so take the row back off and put it in the indented group.
            check(t, on, 8, set)
            val row = content.getChildAt(content.childCount - 1)
            content.removeViewAt(content.childCount - 1)
            sub.addView(row)
        }
        subCheck("Full", prefs.tempoFull) { prefs.tempoFull = it }
        subCheck("Studio", prefs.tempoStudio) { prefs.tempoStudio = it }
        subCheck("Simple", prefs.tempoSimple) { prefs.tempoSimple = it }
        line()
        header("When Concerto detects music in imported file")
        check("Ask me each time", prefs.askMusicEachTime, 12) { prefs.askMusicEachTime = it }
        note("When a file is the first audio in a project, Concerto finds its tempo and offers to set the project tempo.", 14)
    }

    private fun export() {
        check("Show 'How would you like to export?' dialog", prefs.showExportDialog, 14) { prefs.showExportDialog = it }
        line()
        header("Save behavior")
        radio(listOf("Always ask", "Always save to cloud", "Always save to computer"), prefs.saveBehavior, 6) { prefs.saveBehavior = it }
        note("The save dialog is Android's own, so cloud apps such as Drive appear in it next to your device. Concerto has no cloud account of its own.", 6)
        line()
        header("Default WAV format")
        radio(listOf("16-bit PCM", "24-bit PCM", "32-bit float"), prefs.exportBits, 6) { prefs.exportBits = it }
        note("Used as the first choice when you export or share. It is lowered to match your tracks when they are 16-bit or 24-bit. With the export dialog switched off, this format is used straight away.")
    }

    private fun plugins() {
        header("Concerto plugins")
        add(btn("Find plugins", C.m(0xFF4A5163.toInt())) {
            showFindPlugins(act, { (act as? MainActivity)?.openManagePlugins() }) { }
        }, 8)
        val installed = PluginHost.list(act, true)
        note(
            if (installed.isEmpty()) "No plugins installed. A plugin is an app, such as Concerto Piano Roll, that adds an instrument or an effect to the Generate and Effect menus."
            else "Installed: " + installed.joinToString(", ") { it.label + if (PluginHost.isTrusted(act, it.pkg)) "" else " (not trusted yet)" },
            8
        )
        line()
        header("Effect menu organization")
        radio(listOf("Group effects", "Display effects in one flat list"), prefs.effectMenuFlat, 6) { prefs.effectMenuFlat = it }
    }

    private val ZOOM_STATES = listOf("Zoom Default", "Fit project", "Zoom to selection", "1 Pixel per Sample", "4 Pixels per Sample", "8 Pixels per Sample", "1 Pixel per 100 Samples")

}
