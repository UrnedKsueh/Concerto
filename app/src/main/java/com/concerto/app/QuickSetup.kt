package com.concerto.app

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextPaint
import android.text.method.LinkMovementMethod
import android.text.style.ClickableSpan
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.MotionEvent
import android.view.Window
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** A plain panel that draws one picture across its whole area. */
class ArtBox(ctx: Context, private val art: (Canvas, Float, Float) -> Unit) : View(ctx) {
    override fun onDraw(c: Canvas) {
        art(c, width.toFloat(), height.toFloat())
    }
}

/**
 * The first run pages: Select a theme, Clip visualization, UI layout, Audio setup,
 * then App updates, Crash reports and Usage info. Every choice is written to Prefs as soon as it is made,
 * so there is no Cancel. Back goes to the page before. Help, Quick setup opens it again.
 */
class QuickSetup(
    private val act: Activity,
    private val prefs: Prefs,
    private val fullscreen: Boolean,
    private val onDone: () -> Unit,
    /** Runs after every choice so the app behind the pages shows it straight away. */
    private val onLive: () -> Unit,
    private val onFullscreenFix: (Dialog) -> Unit,
    private val openPrefs: (Int) -> Unit
) {
    private val d = act.resources.displayMetrics.density
    private fun dp(v: Int) = (v * d).toInt()
    private val wrap = ViewGroup.LayoutParams.WRAP_CONTENT
    private val match = ViewGroup.LayoutParams.MATCH_PARENT
    private val total = 5
    private var step = 0
    private var wide = true
    private lateinit var dlg: Dialog
    private lateinit var body: FrameLayout
    private lateinit var counter: TextView
    private lateinit var buttons: LinearLayout
    private lateinit var cardView: View
    /** 1 when the page being built was reached with Next, -1 with Back, 0 when it is only being redrawn. */
    private var enterDir = 0
    private var popTheme = false

    /** A quick springy grow back to full size, used when something is picked. */
    private fun pop(v: View, from: Float = 0.85f, delay: Long = 0L) {
        v.scaleX = from
        v.scaleY = from
        v.animate().scaleX(1f).scaleY(1f).setStartDelay(delay).setDuration(260)
            .setInterpolator(OvershootInterpolator(2.2f)).start()
    }

    private fun go(delta: Int) {
        step += delta
        enterDir = delta
        render()
    }

    /** The new page slides in from the side it was reached from while its parts rise in one after another. */
    private fun animatePage(dir: Int) {
        if (dir == 0) return
        body.translationX = dir * dp(40).toFloat()
        body.alpha = 0f
        body.animate().translationX(0f).alpha(1f).setDuration(260).setInterpolator(DecelerateInterpolator(1.8f)).start()
        val first = body.getChildAt(0)
        val col = (first as? ScrollView)?.getChildAt(0) as? ViewGroup ?: return
        for (i in 0 until col.childCount) {
            val v = col.getChildAt(i)
            v.alpha = 0f
            v.translationY = dp(14).toFloat()
            v.animate().alpha(1f).translationY(0f).setStartDelay(70L + i * 55L).setDuration(260)
                .setInterpolator(DecelerateInterpolator(1.6f)).start()
        }
    }

    /** Things that repaint when the accent color changes. Cleared on every page. */
    private val accentListeners = ArrayList<() -> Unit>()
    private val accent get() = Prefs.ACCENTS[prefs.accent.coerceIn(0, 6)]
    private val grey get() = C.m(0xFF565C69.toInt())

    private fun lp(w: Int, h: Int, weight: Float = 0f) = LinearLayout.LayoutParams(w, h, weight)


    fun show() {
        dlg = Dialog(act)
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dlg.setCancelable(false)
        dlg.setCanceledOnTouchOutside(false)
        val dm = act.resources.displayMetrics
        val w = minOf(dp(560), dm.widthPixels - dp(24))
        val h = minOf(dp(440), dm.heightPixels - dp(24))
        wide = w >= dp(520)

        cardView = buildCard()
        dlg.setContentView(cardView)
        // Back goes to the page before. On the first page it does nothing.
        dlg.setOnKeyListener { _, key, ev ->
            if (key == KeyEvent.KEYCODE_BACK && ev.action == KeyEvent.ACTION_UP) {
                if (step > 0) go(-1)
                true
            } else false
        }
        dlg.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout(w, h)
        }
        render()
        dlg.show()
        if (fullscreen) onFullscreenFix(dlg)
        // The panel eases in from slightly smaller.
        cardView.alpha = 0f
        cardView.scaleX = 0.92f
        cardView.scaleY = 0.92f
        cardView.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(280).setInterpolator(DecelerateInterpolator(1.6f)).start()
    }

    /** The dialog's panel. Built again when the theme changes, so its colors follow the new theme. */
    private fun buildCard(): View {
        val title = TextView(act).apply {
            text = "Quick setup"
            textSize = 12f
            setTextColor(C.TEXT)
            setPadding(dp(14), dp(9), dp(14), dp(9))
            setBackgroundColor(C.m(0xFF30343F.toInt()))
        }
        body = FrameLayout(act)
        counter = TextView(act).apply {
            textSize = 12f
            setTextColor(C.TEXT)
        }
        buttons = LinearLayout(act).apply { gravity = Gravity.CENTER_VERTICAL }
        val footer = LinearLayout(act).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(8), dp(14), dp(8))
            addView(counter, lp(0, wrap, 1f))
            addView(buttons, lp(wrap, wrap))
        }
        val card = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(C.m(0xFF2A2E39.toInt()))
                setStroke(dp(1), C.m(0xFF454B5A.toInt()))
                cornerRadius = dp(5).toFloat()
            }
            clipToOutline = true
            addView(title, lp(match, wrap))
            addView(body, lp(match, 0, 1f))
            addView(View(act).apply { setBackgroundColor(C.m(0xFF3B4150.toInt())) }, lp(match, 1))
            addView(footer, lp(match, wrap))
        }
        return card
    }

    /** Applies the choice to the app behind. A theme change also repaints this dialog. */
    private fun live(restyle: Boolean = false) {
        onLive()
        if (restyle) {
            cardView = buildCard()
            dlg.setContentView(cardView)
            render()
            cardView.alpha = 0.4f
            cardView.animate().alpha(1f).setDuration(180).start()
        }
    }

    private fun render() {
        accentListeners.clear()
        body.removeAllViews()
        when (step) {
            0 -> themePage()
            1 -> clipPage()
            2 -> layoutPage()
            3 -> audioPage()
            else -> updatesPage()
        }
        counter.text = (step + 1).toString() + " of " + total
        if (enterDir != 0) {
            counter.alpha = 0f
            counter.animate().alpha(1f).setDuration(220).start()
        }
        buttons.removeAllViews()
        if (step > 0) {
            buttons.addView(btn("Back", grey) { go(-1) }, lp(wrap, wrap))
        }
        if (step == total - 1) {
            buttons.addView(btn("Disable usage info", grey) {
                prefs.usageInfo = false
                finish()
            }, lp(wrap, wrap).apply { marginStart = dp(8) })
            buttons.addView(btn("Accept & continue", accent, true) {
                prefs.updateCheck = true
                prefs.crashReports = true
                prefs.usageInfo = true
                finish()
            }, lp(wrap, wrap).apply { marginStart = dp(8) })
        } else {
            buttons.addView(btn("Next", accent, true) { go(1) }, lp(wrap, wrap).apply { marginStart = dp(8) })
        }
        animatePage(enterDir)
        enterDir = 0
    }

    private fun finish() {
        prefs.setupDone = true
        onDone()
        dlg.dismiss()
    }

    // ---- small widgets ----
    private fun btn(label: String, fill: Int, primary: Boolean = false, onClick: () -> Unit): TextView {
        val b = TextView(act).apply {
            text = label
            textSize = 13f
            setTextColor(C.onFill(fill))
            gravity = Gravity.CENTER
            setPadding(dp(18), dp(9), dp(18), dp(9))
            setOnClickListener { onClick() }
            setOnTouchListener { v, e ->
                when (e.action) {
                    MotionEvent.ACTION_DOWN -> v.animate().scaleX(0.94f).scaleY(0.94f).setDuration(90).start()
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                        v.animate().scaleX(1f).scaleY(1f).setDuration(200).setInterpolator(OvershootInterpolator(2.5f)).start()
                }
                false
            }
        }
        fun paint(color: Int) {
            b.background = GradientDrawable().apply {
                setColor(color)
                cornerRadius = dp(3).toFloat()
            }
        }
        paint(fill)
        if (primary) accentListeners.add { paint(accent) }
        return b
    }

    private fun heading(t: String, center: Boolean = false) = TextView(act).apply {
        text = t
        textSize = 15f
        setTextColor(C.TEXT)
        setTypeface(null, Typeface.BOLD)
        if (center) gravity = Gravity.CENTER
    }

    private fun checkRow(t: String, on: Boolean, set: (Boolean) -> Unit): View {
        val box = TextView(act).apply {
            textSize = 14f
            gravity = Gravity.CENTER
            setTextColor(C.TEXT)
        }
        var state = on
        fun paint() {
            box.text = if (state) "✓" else ""
            box.background = GradientDrawable().apply {
                setColor(if (state) C.m(0xFF4A5163.toInt()) else C.m(0xFF3B4352.toInt()))
                cornerRadius = dp(3).toFloat()
            }
        }
        paint()
        return LinearLayout(act).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(box, lp(dp(22), dp(22)))
            addView(TextView(act).apply {
                text = t
                textSize = 13f
                setTextColor(C.TEXT)
            }, lp(wrap, wrap).apply { marginStart = dp(10) })
            setOnClickListener {
                state = !state
                paint()
                pop(box, 0.6f)
                set(state)
            }
        }
    }

    /** Rows with a round radio, a title and a line under it. Tapping a row picks it. */
    private fun optionList(opts: List<Pair<String, String>>, selected: Int, onPick: (Int) -> Unit): LinearLayout {
        val col = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        val rows = ArrayList<LinearLayout>()
        val dots = ArrayList<RadioDot>()
        var sel = selected
        fun paint() {
            rows.forEachIndexed { i, r ->
                r.background = GradientDrawable().apply {
                    setColor(C.m(0xFF2F3440.toInt()))
                    cornerRadius = dp(3).toFloat()
                    setStroke(dp(1), if (i == sel) accent else C.m(0xFF454B5A.toInt()))
                }
            }
            dots.forEachIndexed { i, v ->
                v.accent = accent
                v.on = i == sel
            }
        }
        opts.forEachIndexed { i, o ->
            val dot = RadioDot(act)
            dots.add(dot)
            val texts = LinearLayout(act).apply {
                orientation = LinearLayout.VERTICAL
                addView(TextView(act).apply {
                    text = o.first
                    textSize = 13f
                    setTextColor(C.TEXT)
                })
                addView(TextView(act).apply {
                    text = o.second
                    textSize = 12f
                    setTextColor(C.m(0xFFC3C9D6.toInt()))
                })
            }
            val row = LinearLayout(act).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(14), dp(12), dp(14), dp(12))
                addView(dot, lp(dp(20), dp(20)))
                addView(texts, lp(0, wrap, 1f).apply { marginStart = dp(14) })
                setOnClickListener {
                    sel = i
                    paint()
                    pop(this, 0.97f)
                    onPick(i)
                }
            }
            rows.add(row)
            col.addView(row, lp(match, wrap).apply { if (i > 0) topMargin = dp(8) })
        }
        paint()
        accentListeners.add { paint() }
        return col
    }

    /** A page that scrolls when the screen is short. */
    private fun scrollPage(centered: Boolean, build: LinearLayout.() -> Unit) {
        val col = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            if (centered) gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(24), dp(22), dp(24), dp(16))
            build()
        }
        body.addView(ScrollView(act).apply {
            isFillViewport = true
            addView(col)
        }, FrameLayout.LayoutParams(match, match))
    }

    private fun linkLine(lead: String, label: String, page: Int): TextView {
        val sb = SpannableStringBuilder(lead)
        val from = sb.length
        sb.append(label)
        sb.setSpan(object : ClickableSpan() {
            override fun onClick(w: View) {
                openPrefs(page)
            }

            override fun updateDrawState(ds: TextPaint) {
                ds.color = 0xFF8D9BFF.toInt()
                ds.isUnderlineText = true
            }
        }, from, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        sb.append(".")
        return TextView(act).apply {
            text = sb
            movementMethod = LinkMovementMethod.getInstance()
            textSize = 12.5f
            setTextColor(C.TEXT)
        }
    }

    /** A heading, a paragraph and, when [linkLead] is given, a line ending in a link to a Preferences page. */
    private fun LinearLayout.section(title: String, para: String, top: Int, linkLead: String? = null, linkLabel: String = "", page: Int = 0) {
        addView(heading(title), lp(match, wrap).apply { topMargin = dp(top) })
        addView(TextView(act).apply {
            text = para
            textSize = 12.5f
            setTextColor(C.TEXT)
        }, lp(match, wrap).apply { topMargin = dp(8) })
        if (linkLead != null) addView(linkLine(linkLead, linkLabel, page), lp(match, wrap).apply { topMargin = dp(10) })
    }

    // ---- pages ----
    private fun themePage() = scrollPage(true) {
        addView(heading("Select a theme", true))
        val cards = ArrayList<PreviewView>()
        val dots = ArrayList<RadioDot>()
        fun paint() {
            dots.forEachIndexed { i, v ->
                v.accent = accent
                v.on = i == prefs.theme
            }
            cards.forEach { it.invalidate() }
        }
        val row = LinearLayout(act)
        listOf("Light", "Dark").forEachIndexed { i, name ->
            val card = PreviewView(act, 1.4f) { c, w, h -> PrefArt.theme(c, w, h, i == 1, accent) }
            val dot = RadioDot(act)
            cards.add(card)
            dots.add(dot)
            val under = LinearLayout(act).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(dot, lp(dp(18), dp(18)))
                addView(TextView(act).apply {
                    text = name
                    textSize = 13f
                    setTextColor(C.TEXT)
                }, lp(wrap, wrap).apply { marginStart = dp(8) })
            }
            val col = LinearLayout(act).apply {
                orientation = LinearLayout.VERTICAL
                addView(card, lp(dp(96), wrap))
                addView(under, lp(wrap, wrap).apply { topMargin = dp(8) })
                setOnClickListener {
                    prefs.theme = i
                    popTheme = true
                    live(true)
                }
            }
            row.addView(col, lp(wrap, wrap).apply { if (i > 0) marginStart = dp(24) })
        }
        paint()
        accentListeners.add { paint() }
        addView(row, lp(wrap, wrap).apply { topMargin = dp(18) })
        if (popTheme) {
            popTheme = false
            pop(row.getChildAt(prefs.theme.coerceIn(0, 1)), 0.9f)
        }

        val checks = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            addView(checkRow("Follow system theme", prefs.followSystemTheme) {
                prefs.followSystemTheme = it
                live(true)
            })
            addView(
                checkRow("Enable high-contrast", prefs.highContrast) { prefs.highContrast = it },
                lp(wrap, wrap).apply { topMargin = dp(10) }
            )
        }
        addView(checks, lp(wrap, wrap).apply { topMargin = dp(18) })

        addView(TextView(act).apply {
            text = "Accent color"
            textSize = 13f
            setTextColor(C.TEXT)
            gravity = Gravity.CENTER
        }, lp(wrap, wrap).apply { topMargin = dp(18) })
        val swatches = LinearLayout(act)
        val views = ArrayList<View>()
        val entering = enterDir != 0
        fun paintSwatches(animate: Boolean = true) {
            views.forEachIndexed { i, v ->
                v.background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Prefs.ACCENTS[i])
                    if (i == prefs.accent) setStroke(dp(2), C.TEXT)
                }
                val to = if (i == prefs.accent) 1.2f else 1f
                if (animate) v.animate().scaleX(to).scaleY(to).setDuration(220).setInterpolator(OvershootInterpolator(2.5f)).start()
                else { v.scaleX = to; v.scaleY = to }
            }
        }
        Prefs.ACCENTS.forEachIndexed { i, _ ->
            val v = View(act).apply {
                setOnClickListener {
                    prefs.accent = i
                    paintSwatches()
                    accentListeners.forEach { it() }
                    live()
                }
            }
            views.add(v)
            swatches.addView(v, lp(dp(22), dp(22)).apply { if (i > 0) marginStart = dp(10) })
        }
        paintSwatches(false)
        if (entering) views.forEachIndexed { i, v -> pop(v, 0f, 260L + i * 45L) }
        addView(swatches, lp(wrap, wrap).apply { topMargin = dp(10) })
    }

    private fun clipPage() {
        var sel = if (prefs.clipColorful) 0 else 1
        val art = ArtBox(act) { c, w, h -> PrefArt.clipGrid(c, w, h, sel == 0) }
        val list = optionList(
            listOf("Colorful" to "Every track gets its own color", "Soft" to "Pale clips in one shared style"),
            sel
        ) {
            sel = it
            prefs.clipColorful = it == 0
            art.invalidate()
            live()
        }
        if (wide) {
            val left = LinearLayout(act).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(24), dp(22), dp(24), dp(16))
                addView(heading("Clip visualization"))
                addView(list, lp(match, wrap).apply { topMargin = dp(18) })
            }
            val row = LinearLayout(act).apply {
                addView(ScrollView(act).apply { addView(left) }, lp(0, match, 1f))
                addView(art, lp(dp(280), match))
            }
            body.addView(row, FrameLayout.LayoutParams(match, match))
        } else {
            scrollPage(false) {
                addView(heading("Clip visualization"))
                addView(list, lp(match, wrap).apply { topMargin = dp(18) })
                addView(art, lp(match, dp(170)).apply { topMargin = dp(16) })
            }
        }
    }

    private fun layoutPage() = scrollPage(false) {
        addView(heading("What UI layout (workspace) do you want?"))
        addView(
            optionList(
                listOf(
                    "Simple" to "A clean layout with the essentials",
                    "Full" to "Every editing tool on one screen"
                ),
                prefs.workspace
            ) {
                prefs.workspace = it
                live()
            },
            lp(match, wrap).apply { topMargin = dp(18) }
        )
        addView(TextView(act).apply {
            text = "You can switch between Simple, Full and Studio at any time from the Workspace menu at the top right."
            textSize = 12.5f
            setTextColor(C.TEXT)
        }, lp(match, wrap).apply { topMargin = dp(14) })
    }

    private fun audioPage() = scrollPage(false) {
        section(
            "Playback and recording",
            "Concerto plays through your device's speaker or headphones and records from its microphone. Android picks the devices.",
            0
        )
        section(
            "Sample rate",
            "Concerto works at " + SR + " Hz with 32-bit float samples. You can pick 44100 or 48000 Hz later in Preferences, under Audio settings.",
            18, "You can see these anytime in ", "Preferences → Audio settings", 2
        )
        section(
            "Microphone",
            "The first time you record, Android asks if Concerto may use the microphone.",
            18
        )
    }

    private fun updatesPage() = scrollPage(false) {
        section(
            "App updates",
            "Concerto can tell you about new versions. There is no update server yet, so nothing is checked for now.",
            0, "You can turn this off anytime in ", "Preferences → General", 0
        )
        section(
            "Crash reports",
            "Crash reports could help fix bugs. Nothing is sent over the network yet, and your choice is stored for later.",
            14, "You can turn this off anytime in ", "Preferences → General", 0
        )
        section(
            "Usage info",
            "Anonymous usage counts could show which features matter. Nothing is sent yet, and your choice is stored for later.",
            14, "You can disable this anytime in ", "Preferences → General", 0
        )
    }
}
