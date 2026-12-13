package com.concerto.app.pianoroll

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.ScrollView
import android.widget.TextView
import java.util.Locale
import kotlin.math.abs

/**
 * The sound editor that docks under the piano roll, laid out in tabs: OSC (sub, two wavetable oscillators,
 * noise and the filter side by side), MIX, FX, MOD (envelopes and LFOs) and MATRIX tabs. Every control changes
 * the patch right away. The host is told before a change starts (so it can save an undo step), after each
 * change, and when the finger lifts (so it can play a test note).
 */
class SoundPanel(ctx: Context, private val host: Host) : LinearLayout(ctx) {
    interface Host {
        fun patch(): Patch
        fun beforeChange()
        fun changed()
        fun released()
        fun loadPreset(i: Int)
        fun testNote()
        fun hidePanel()
    }

    private val d = resources.displayMetrics.density
    private fun dp(v: Int) = (v * d).toInt()
    private val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
    private val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

    private val tabNames = listOf("WAVES", "LEVELS", "FX", "ENV/LFO", "ROUTING")
    private var tab = 0
    private var modSel = 0
    private var curPreset = -1
    private val memory = HashMap<String, Float>()
    private val tabItems = ArrayList<LinearLayout>()
    private val tabDots = ArrayList<GradientDrawable>()
    private val tabTexts = ArrayList<TextView>()
    private lateinit var presetBtn: TextView
    private val vScroll = ScrollView(ctx)
    private var hs: HorizontalScrollView? = null
    private lateinit var row: LinearLayout

    /** The displays and knobs of the open tab that move while a note plays, and what each one shows. */
    private class LiveItem(val kind: Int, val view: View)
    private val liveItems = ArrayList<LiveItem>()

    private companion object {
        const val L_WAVE_A = 1
        const val L_WAVE_B = 2
        const val L_FILTER = 3
        const val L_ENV1 = 4
        const val L_ENV2 = 5
        const val L_LFO1 = 6
        const val L_LFO2 = 7
        const val L_K_APOS = 8
        const val L_K_BPOS = 9
        const val L_K_AWARP = 10
        const val L_K_BWARP = 11
        const val L_K_CUT = 12
        const val L_K_RES = 13
        const val L_K_DRIVE = 14
        const val L_MATRIX = 20     // plus the slot number
    }

    private fun <T : View> reg(kind: Int, v: T): T {
        liveItems.add(LiveItem(kind, v))
        return v
    }

    /**
     * Moves the open tab with a note that is playing: the wavetable position, the envelope dot, the LFO dot, the filter
     * curve, the knob rings and the matrix bars. Pass null when nothing plays and they go back to their resting look.
     */
    fun live(v: Synth.Vis?) {
        if (visibility != View.VISIBLE) return
        val on = v != null && v.on
        val onB = on && host.patch().oscB.on
        for (item in liveItems) {
            val w = item.view
            when (item.kind) {
                L_WAVE_A -> (w as WaveView).setLive(if (on) v!!.aPos.toFloat() else -1f, if (on) v!!.aWarp.toFloat() else 0f)
                L_WAVE_B -> (w as WaveView).setLive(if (onB) v!!.bPos.toFloat() else -1f, if (onB) v!!.bWarp.toFloat() else 0f)
                L_FILTER -> (w as FilterView).setLive(if (on) v!!.cutoff.toFloat() else 0f, if (on) v!!.res.toFloat() else 0f)
                L_ENV1, L_ENV2 -> (w as EnvView).setLive(if (on) v!!.t else -1.0, if (on) v!!.gateT else -1.0)
                L_LFO1 -> (w as LfoView).setLive(if (on) v!!.lfo1Cyc else -1.0, if (on) v!!.lfo1 else 0.0)
                L_LFO2 -> (w as LfoView).setLive(if (on) v!!.lfo2Cyc else -1.0, if (on) v!!.lfo2 else 0.0)
                L_K_APOS -> (w as Knob).setLive(if (on) v!!.aPos.toFloat() else Float.NaN)
                L_K_BPOS -> (w as Knob).setLive(if (onB) v!!.bPos.toFloat() else Float.NaN)
                L_K_AWARP -> (w as Knob).setLive(if (on) v!!.aWarp.toFloat() else Float.NaN)
                L_K_BWARP -> (w as Knob).setLive(if (onB) v!!.bWarp.toFloat() else Float.NaN)
                L_K_CUT -> (w as Knob).setLive(if (on) v!!.cutoff.toFloat() else Float.NaN)
                L_K_RES -> (w as Knob).setLive(if (on) v!!.res.toFloat() else Float.NaN)
                L_K_DRIVE -> (w as Knob).setLive(if (on) v!!.drive.toFloat() else Float.NaN)
                else -> if (item.kind >= L_MATRIX) {
                    val m = host.patch().mods[(item.kind - L_MATRIX).coerceIn(0, 5)]
                    val amount = if (on && m.src != 0 && m.dst != 0) (v!!.src[m.src.coerceIn(0, 7)] * m.amt).toFloat() else Float.NaN
                    (w as Param).setLive(amount)
                }
            }
        }
    }

    private val pct = { v: Float -> Math.round(v * 100f).toString() + "%" }
    private val secs = { v: Float -> if (v < 1f) Math.round(v * 1000f).toString() + " ms" else String.format(Locale.US, "%.2f s", v) }
    private val spct = { v: Float -> (if (v > 0.004f) "+" else "") + Math.round(v * 100f).toString() + "%" }
    private val panFmt = { v: Float -> if (abs(v) < 0.01f) "C" else if (v < 0f) "L" + Math.round(-v * 100f) else "R" + Math.round(v * 100f) }
    private val signed = { v: Int -> if (v > 0) "+" + v else v.toString() }

    init {
        orientation = VERTICAL
        setBackgroundColor(0xFF181C21.toInt())

        // Preset bar: previous, name, next.
        val head = LinearLayout(ctx)
        head.orientation = HORIZONTAL
        head.gravity = Gravity.CENTER_VERTICAL
        head.setPadding(dp(6), dp(6), dp(6), dp(2))
        head.addView(chip("‹", 40) { stepPreset(-1) }.also { it.gravity = Gravity.CENTER }, LinearLayout.LayoutParams(WRAP, WRAP).apply { marginEnd = dp(4) })
        presetBtn = chip("", 40) { v -> pick(v, Patch.PRESETS.map { it.name }, curPreset) { i -> load(i) } }
        presetBtn.setTextColor(C.BLUE)
        head.addView(presetBtn, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginEnd = dp(4) })
        head.addView(chip("›", 40) { stepPreset(1) }.also { it.gravity = Gravity.CENTER }, LinearLayout.LayoutParams(WRAP, WRAP).apply { marginEnd = dp(8) })
        head.addView(chip("▶", 40) { host.testNote() }.also { it.gravity = Gravity.CENTER }, LinearLayout.LayoutParams(WRAP, WRAP).apply { marginEnd = dp(4) })
        head.addView(chip("▾", 40) { host.hidePanel() }.also { it.gravity = Gravity.CENTER }, LinearLayout.LayoutParams(WRAP, WRAP))
        addView(head, LinearLayout.LayoutParams(MATCH, WRAP))

        // Big tabs with a power light each: OSC / MIX / FX / MATRIX.
        val tabRow = LinearLayout(ctx)
        tabRow.orientation = HORIZONTAL
        tabRow.setPadding(dp(6), dp(2), dp(3), dp(4))
        for (i in tabNames.indices) {
            val item = LinearLayout(ctx)
            item.orientation = VERTICAL
            item.gravity = Gravity.CENTER
            val dotBg = GradientDrawable()
            dotBg.shape = GradientDrawable.OVAL
            val dot = View(ctx)
            dot.background = dotBg
            val tv = TextView(ctx)
            tv.text = tabNames[i]
            tv.textSize = 12f
            tv.typeface = android.graphics.Typeface.DEFAULT_BOLD
            tv.letterSpacing = 0.1f
            item.addView(dot, LinearLayout.LayoutParams(dp(5), dp(5)).apply { bottomMargin = dp(3) })
            item.addView(tv, LinearLayout.LayoutParams(WRAP, WRAP))
            item.setOnClickListener { select(i) }
            tabItems.add(item)
            tabDots.add(dotBg)
            tabTexts.add(tv)
            tabRow.addView(item, LinearLayout.LayoutParams(0, dp(42), 1f).apply { marginEnd = dp(3) })
        }
        addView(tabRow, LinearLayout.LayoutParams(MATCH, WRAP))

        addView(vScroll, LinearLayout.LayoutParams(MATCH, 0, 1f))
        styleTabs()
        refresh()
    }

    fun setPresetLabel(name: String) {
        presetBtn.text = "♪  " + name + "  ▾"
    }

    private fun load(i: Int) {
        curPreset = i
        host.loadPreset(i)
    }

    private fun stepPreset(delta: Int) {
        val n = Patch.PRESETS.size
        val i = if (curPreset < 0) (if (delta > 0) 0 else n - 1) else (curPreset + delta + n) % n
        load(i)
    }

    private fun select(i: Int) {
        tab = i
        hs = null
        styleTabs()
        refresh()
        vScroll.scrollTo(0, 0)
    }

    private fun styleTabs() {
        for (i in tabItems.indices) {
            val on = i == tab
            tabItems[i].background = rippleBg(if (on) 0xFF343D48.toInt() else 0xFF232A31.toInt(), dp(5).toFloat())
            tabTexts[i].setTextColor(if (on) 0xFFFFFFFF.toInt() else 0xFF8D99A8.toInt())
            tabDots[i].setColor(if (on) C.GO else 0xFF3A424C.toInt())
        }
    }

    /** Rebuilds the open tab from the patch. Called after a preset, undo or redo replaces the sound. */
    fun refresh() {
        setPresetLabel(host.patch().name)
        val sx = hs?.scrollX ?: 0
        liveItems.clear()
        vScroll.removeAllViews()
        if (tab == 4) {
            val col = LinearLayout(context)
            col.orientation = VERTICAL
            col.setPadding(dp(8), dp(6), dp(8), dp(14))
            matrixInto(col)
            vScroll.addView(col)
            hs = null
        } else {
            row = LinearLayout(context)
            row.orientation = HORIZONTAL
            row.setPadding(dp(8), dp(6), dp(8), dp(10))
            when (tab) {
                0 -> oscTab()
                1 -> mixTab()
                2 -> fxTab()
                else -> modTab()
            }
            val h = HorizontalScrollView(context)
            h.isHorizontalScrollBarEnabled = false
            h.addView(row)
            vScroll.addView(h)
            hs = h
            if (sx > 0) h.post { h.scrollTo(sx, 0) }
        }
    }

    // ---- building blocks ----

    private fun chip(label: String, minH: Int = 44, click: (View) -> Unit): TextView {
        val t = TextView(context)
        t.text = label
        t.textSize = 13f
        t.setTextColor(C.TEXT)
        t.gravity = Gravity.CENTER_VERTICAL
        t.setPadding(dp(12), 0, dp(12), 0)
        t.minHeight = dp(minH)
        t.maxLines = 1
        t.ellipsize = TextUtils.TruncateAt.END
        t.background = rippleBg(C.PANEL2, dp(5).toFloat())
        t.setOnClickListener(click)
        return t
    }

    /** A flat dropdown label for a module header: dark text on the grey bar. */
    private fun hdrChip(label: String, click: (View) -> Unit): TextView {
        val t = TextView(context)
        t.text = label
        t.textSize = 12f
        t.typeface = android.graphics.Typeface.DEFAULT_BOLD
        t.setTextColor(C.HEADER_TXT)
        t.gravity = Gravity.CENTER
        t.setPadding(dp(6), 0, dp(6), 0)
        t.maxLines = 1
        t.ellipsize = TextUtils.TruncateAt.END
        t.background = rippleBg(0x22000000, dp(4).toFloat())
        t.setOnClickListener(click)
        return t
    }

    private fun pick(anchor: View, items: List<String>, current: Int, onPick: (Int) -> Unit) {
        val m = PopupMenu(context, anchor)
        items.forEachIndexed { i, s -> m.menu.add(0, i, i, (if (i == current) "✓ " else "") + s) }
        m.setOnMenuItemClickListener { onPick(it.itemId); true }
        m.show()
    }

    /** A module card: grey header with an optional power light and extra header content, then the body. */
    private fun module(title: String, widthDp: Int, dark: Boolean = false, led: Led? = null, extra: View? = null): LinearLayout {
        val card = LinearLayout(context)
        card.orientation = VERTICAL
        card.background = GradientDrawable().apply {
            setColor(if (dark) C.DARKMOD else C.KNOBBG)
            cornerRadius = dp(5).toFloat()
            setStroke(dp(1), 0xFF0C1014.toInt())
        }
        card.clipToOutline = true
        val head = LinearLayout(context)
        head.orientation = HORIZONTAL
        head.gravity = Gravity.CENTER_VERTICAL
        head.setBackgroundColor(if (dark) 0xFF232A33.toInt() else C.HEADER)
        head.setPadding(dp(6), 0, dp(6), 0)
        if (led != null) head.addView(led, LinearLayout.LayoutParams(WRAP, WRAP).apply { marginEnd = dp(4) })
        if (title.isNotEmpty()) {
            val t = TextView(context)
            t.text = title
            t.textSize = 12f
            t.typeface = android.graphics.Typeface.DEFAULT_BOLD
            t.letterSpacing = 0.06f
            t.setTextColor(if (dark) C.TEXT else C.HEADER_TXT)
            head.addView(t, LinearLayout.LayoutParams(WRAP, WRAP).apply { marginEnd = dp(8) })
        }
        if (extra != null) head.addView(extra, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
        card.addView(head, LinearLayout.LayoutParams(MATCH, dp(32)))
        row.addView(card, LinearLayout.LayoutParams(dp(widthDp), WRAP).apply { marginEnd = dp(8); gravity = Gravity.TOP })
        return card
    }

    /** A row of knobs (fixed width) and other views (the leftover width). */
    private fun krow(card: LinearLayout, vararg views: View) {
        val r = LinearLayout(context)
        r.orientation = HORIZONTAL
        r.gravity = Gravity.CENTER_VERTICAL
        for (v in views) {
            val lp = if (v is Knob) LinearLayout.LayoutParams(dp(60), WRAP) else LinearLayout.LayoutParams(0, WRAP, 1f)
            if (v !is Knob) lp.setMargins(dp(2), 0, dp(2), 0)
            r.addView(v, lp)
        }
        r.setPadding(dp(3), dp(2), dp(3), dp(0))
        card.addView(r, LinearLayout.LayoutParams(MATCH, WRAP))
    }

    private fun knob(
        label: String, lo: Float, hi: Float, def: Float,
        get: () -> Float, set: (Float) -> Unit, fmt: (Float) -> String,
        log: Boolean = false, bipolar: Boolean = false, steps: Int = 0, dark: Boolean = false, after: (() -> Unit)? = null
    ): Knob {
        val k = Knob(context, label, lo, hi, def, fmt, log, bipolar, steps, dark)
        k.value = get().coerceIn(lo, hi)
        k.onBegin = { host.beforeChange() }
        k.onChange = { v -> set(v); host.changed(); after?.invoke() }
        k.onEnd = { host.released() }
        return k
    }

    private fun numBox(label: String, lo: Int, hi: Int, step: Int, get: () -> Int, set: (Int) -> Unit): NumBox {
        val n = NumBox(context, label, lo, hi, step, signed)
        n.value = get().coerceIn(lo, hi)
        n.onBegin = { host.beforeChange() }
        n.onChange = { v -> set(v); host.changed() }
        n.onEnd = { host.released() }
        return n
    }

    /** A power light for a level that has no switch of its own: off sets it to 0 and on brings the old value back. */
    private fun powerLed(key: String, get: () -> Float, set: (Float) -> Unit, restore: Float): Led {
        val l = Led(context)
        l.on = get() > 0.005f
        l.onToggle = { on ->
            host.beforeChange()
            if (on) set(memory[key] ?: restore) else { memory[key] = get(); set(0f) }
            host.changed()
            host.released()
            refresh()
        }
        return l
    }

    private fun space(h: Int): View = View(context).also { it.minimumHeight = dp(h) }

    private fun padded(card: LinearLayout, v: View, hPad: Int = 6, top: Int = 6) {
        card.addView(v, LinearLayout.LayoutParams(MATCH, WRAP).apply { setMargins(dp(hPad), dp(top), dp(hPad), 0) })
    }

    // ---- OSC tab ----

    private fun oscTab() {
        fun p() = host.patch()

        // SUB
        run {
            val card = module("SUB", 92, led = powerLed("sub", { p().sub }, { p().sub = it }, 0.5f))
            krow(card, knob("LEVEL", 0f, 1f, 0f, { p().sub }, { p().sub = it }, pct))
            card.addView(space(40))
        }
        oscCard(false)
        oscCard(true)
        // NOISE
        run {
            val card = module("NOISE", 92, led = powerLed("noise", { p().noise }, { p().noise = it }, 0.3f))
            krow(card, knob("LEVEL", 0f, 1f, 0f, { p().noise }, { p().noise = it }, pct))
            card.addView(space(40))
        }
        filterCard()
    }

    private fun oscCard(isB: Boolean) {
        fun o(): Osc = if (isB) host.patch().oscB else host.patch().oscA
        val wave = reg(if (isB) L_WAVE_B else L_WAVE_A, WaveView(context, 104))
        wave.table = o().table
        wave.pos = o().pos
        wave.warp = o().warp
        wave.warpAmt = o().warpAmt

        val led = Led(context)
        led.on = o().on
        led.onToggle = { on ->
            host.beforeChange()
            o().on = on
            host.changed()
            host.released()
        }
        val n = Wavetables.NAMES.size
        fun tName() = Wavetables.NAMES[o().table] + " ▾"
        fun setTable(i: Int, btn: TextView) {
            host.beforeChange()
            o().table = i
            host.changed()
            wave.table = i
            btn.text = tName()
            host.released()
        }
        val tblBtn = hdrChip(tName()) { v ->
            pick(v, Wavetables.NAMES, o().table) { i -> setTable(i, v as TextView) }
        }
        val prev = hdrChip("‹") { setTable((o().table + n - 1) % n, tblBtn) }
        val next = hdrChip("›") { setTable((o().table + 1) % n, tblBtn) }
        val extra = LinearLayout(context)
        extra.orientation = HORIZONTAL
        extra.gravity = Gravity.CENTER_VERTICAL
        extra.addView(tblBtn, LinearLayout.LayoutParams(0, dp(24), 1f).apply { marginEnd = dp(3) })
        extra.addView(prev, LinearLayout.LayoutParams(dp(24), dp(24)).apply { marginEnd = dp(3) })
        extra.addView(next, LinearLayout.LayoutParams(dp(24), dp(24)))
        val card = module(if (isB) "OSC B" else "OSC A", 336, led = led, extra = extra)

        // tuning boxes
        val tune = LinearLayout(context)
        tune.orientation = HORIZONTAL
        for (nb in listOf(
            numBox("OCT", -3, 3, 1, { o().oct }, { o().oct = it }),
            numBox("SEM", -12, 12, 1, { o().semi }, { o().semi = it }),
            numBox("FIN", -100, 100, 5, { Math.round(o().fine) }, { o().fine = it.toFloat() })
        )) tune.addView(nb, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginEnd = dp(5) })
        padded(card, tune)
        padded(card, wave)

        val posK = reg(if (isB) L_K_BPOS else L_K_APOS, knob("WT POS", 0f, 1f, 0f, { o().pos }, { o().pos = it }, pct, after = { wave.pos = o().pos }))
        wave.onBegin = { host.beforeChange() }
        wave.onPos = { v -> o().pos = v; host.changed(); posK.value = v }
        wave.onEnd = { host.released() }
        krow(
            card, posK,
            knob("UNISON", 1f, 7f, 1f, { o().voices.toFloat() }, { o().voices = Math.round(it) }, { Math.round(it).toString() }, steps = 6),
            knob("DETUNE", 0f, 60f, 12f, { o().detune }, { o().detune = it }, { Math.round(it).toString() + " ct" }),
            knob("STEREO", 0f, 1f, 0.7f, { o().width }, { o().width = it }, pct),
            knob("PAN", -1f, 1f, 0f, { o().pan }, { o().pan = it }, panFmt, bipolar = true)
        )

        val modes = if (isB) Patch.WARPS else Patch.WARPS.subList(0, Patch.WARPS_A)
        fun wName() = (if (o().warp == 0) "OFF" else Patch.WARPS[o().warp.coerceIn(0, Patch.WARPS.size - 1)]) + " ▾"
        val warpBtn = chip(wName(), 34) { v ->
            pick(v, modes, o().warp) { i ->
                host.beforeChange()
                o().warp = i
                host.changed()
                wave.warp = i
                (v as TextView).text = wName()
                host.released()
            }
        }
        warpBtn.setTextColor(C.AMBER)
        warpBtn.textSize = 12f
        warpBtn.gravity = Gravity.CENTER
        val warpK = reg(if (isB) L_K_BWARP else L_K_AWARP, knob("WARP", 0f, 1f, 0f, { o().warpAmt }, { o().warpAmt = it }, pct, after = { wave.warpAmt = o().warpAmt }))
        krow(
            card,
            warpK,
            warpBtn,
            knob("LEVEL", 0f, 1f, 1f, { o().level }, { o().level = it }, pct)
        )
        card.addView(space(6))
    }

    private fun filterCard() {
        fun p() = host.patch()
        val fv = reg(L_FILTER, FilterView(context, 84))
        fv.set(p().fType, p().cutoff, p().res)
        val n = Patch.FILTERS.size
        fun fName() = Patch.FILTERS[p().fType] + " ▾"
        fun setType(i: Int, btn: TextView) {
            host.beforeChange()
            p().fType = i
            host.changed()
            fv.set(p().fType, p().cutoff, p().res)
            btn.text = fName()
            host.released()
        }
        val typeBtn = hdrChip(fName()) { v -> pick(v, Patch.FILTERS, p().fType) { i -> setType(i, v as TextView) } }
        val prev = hdrChip("‹") { setType((p().fType + n - 1) % n, typeBtn) }
        val next = hdrChip("›") { setType((p().fType + 1) % n, typeBtn) }
        val extra = LinearLayout(context)
        extra.orientation = HORIZONTAL
        extra.gravity = Gravity.CENTER_VERTICAL
        extra.addView(typeBtn, LinearLayout.LayoutParams(0, dp(24), 1f).apply { marginEnd = dp(3) })
        extra.addView(prev, LinearLayout.LayoutParams(dp(24), dp(24)).apply { marginEnd = dp(3) })
        extra.addView(next, LinearLayout.LayoutParams(dp(24), dp(24)))
        val card = module("FILTER", 336, extra = extra)
        padded(card, fv)
        val upd = { fv.set(p().fType, p().cutoff, p().res) }
        krow(
            card,
            reg(L_K_CUT, knob("CUTOFF", 30f, 18000f, 1800f, { p().cutoff }, { p().cutoff = it },
                { if (it >= 1000f) String.format(Locale.US, "%.1fk", it / 1000f) else Math.round(it).toString() }, log = true, after = upd)),
            reg(L_K_RES, knob("RES", 0f, 1f, 0.25f, { p().res }, { p().res = it }, pct, after = upd)),
            reg(L_K_DRIVE, knob("DRIVE", 0f, 1f, 0f, { p().drive }, { p().drive = it }, pct)),
            knob("KEY", 0f, 1f, 0f, { p().keytrack }, { p().keytrack = it }, pct),
            knob("ENV 2", -5f, 5f, 2.5f, { p().envAmt }, { p().envAmt = it }, { String.format(Locale.US, "%+.1f oct", it) }, bipolar = true)
        )
        card.addView(space(6))
    }

    // ---- MIX tab ----

    private fun mixTab() {
        fun p() = host.patch()
        val card = module("MIXER", 348)
        val faders = LinearLayout(context)
        faders.orientation = HORIZONTAL
        fun fader(label: String, def: Float, get: () -> Float, set: (Float) -> Unit): Fader {
            val f = Fader(context, label, def, pct)
            f.value = get().coerceIn(0f, 1f)
            f.onBegin = { host.beforeChange() }
            f.onChange = { v -> set(v); host.changed() }
            f.onEnd = { host.released() }
            return f
        }
        for (f in listOf(
            fader("OSC A", 1f, { p().oscA.level }, { p().oscA.level = it }),
            fader("OSC B", 0.7f, { p().oscB.level }, { p().oscB.level = it }),
            fader("SUB", 0f, { p().sub }, { p().sub = it }),
            fader("NOISE", 0f, { p().noise }, { p().noise = it }),
            fader("MAIN", 0.6f, { p().volume }, { p().volume = it })
        )) faders.addView(f, LinearLayout.LayoutParams(0, WRAP, 1f))
        padded(card, faders, 6, 8)
        card.addView(space(8))
    }

    // ---- FX tab ----

    private fun fxTab() {
        fun p() = host.patch()
        run {
            val card = module("CHORUS", 110, led = powerLed("chorus", { p().chorus }, { p().chorus = it }, 0.5f))
            krow(card, knob("MIX", 0f, 1f, 0f, { p().chorus }, { p().chorus = it }, pct))
            card.addView(space(30))
        }
        run {
            val card = module("DELAY", 210, led = powerLed("delay", { p().delayMix }, { p().delayMix = it }, 0.3f))
            val divBtn = chip("Time  " + Patch.DELAY_DIVS[p().delayDiv].first + " ▾", 34) { v ->
                pick(v, Patch.DELAY_DIVS.map { it.first }, p().delayDiv) { i ->
                    host.beforeChange()
                    p().delayDiv = i
                    host.changed()
                    (v as TextView).text = "Time  " + Patch.DELAY_DIVS[i].first + " ▾"
                    host.released()
                }
            }
            divBtn.gravity = Gravity.CENTER
            padded(card, divBtn, 8, 8)
            krow(
                card,
                knob("FEEDBACK", 0f, 0.92f, 0.4f, { p().delayFb }, { p().delayFb = it }, pct),
                knob("MIX", 0f, 1f, 0f, { p().delayMix }, { p().delayMix = it }, pct)
            )
        }
        run {
            val card = module("REVERB", 150, led = powerLed("reverb", { p().reverbMix }, { p().reverbMix = it }, 0.3f))
            krow(
                card,
                knob("SIZE", 0f, 1f, 0.5f, { p().reverbSize }, { p().reverbSize = it }, pct),
                knob("MIX", 0f, 1f, 0f, { p().reverbMix }, { p().reverbMix = it }, pct)
            )
            card.addView(space(30))
        }
    }

    // ---- MOD tab: envelopes and LFOs ----

    private fun modTab() {
        fun p() = host.patch()
        val names = listOf("ENV 1", "ENV 2", "LFO 1", "LFO 2")
        val tabs = LinearLayout(context)
        tabs.orientation = HORIZONTAL
        for (i in names.indices) {
            val on = i == modSel
            val t = TextView(context)
            t.text = names[i]
            t.textSize = 12f
            t.typeface = android.graphics.Typeface.DEFAULT_BOLD
            t.gravity = Gravity.CENTER
            t.setTextColor(if (on) 0xFFFFFFFF.toInt() else 0xFF8D99A8.toInt())
            t.background = rippleBg(if (on) 0xFF1E9BD7.toInt() else 0x00000000, dp(3).toFloat())
            t.setOnClickListener { modSel = i; refresh() }
            tabs.addView(t, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply { setMargins(dp(1), dp(4), dp(1), dp(4)) })
        }
        val card = module("", 360, dark = true, extra = tabs)

        if (modSel < 2) {
            fun e(): Env = if (modSel == 0) p().amp else p().env2
            val ev = reg(if (modSel == 0) L_ENV1 else L_ENV2, EnvView(context, C.BLUE, 128))
            ev.set(e())
            padded(card, ev, 8, 8)
            val upd = { ev.set(e()) }
            krow(
                card,
                knob("ATK", 0.001f, 4f, 0.003f, { e().a }, { e().a = it }, secs, log = true, dark = true, after = upd),
                knob("DEC", 0.01f, 4f, 0.25f, { e().d }, { e().d = it }, secs, log = true, dark = true, after = upd),
                knob("SUS", 0f, 1f, 0f, { e().s }, { e().s = it }, pct, dark = true, after = upd),
                knob("REL", 0.01f, 6f, 0.25f, { e().r }, { e().r = it }, secs, log = true, dark = true, after = upd)
            )
            hintIn(card, if (modSel == 0) "Env 1 shapes the volume of every note." else "Env 2 opens the filter by the ENV 2 knob, and can go anywhere in the MATRIX tab.")
        } else {
            fun l(): Lfo = if (modSel == 2) p().lfo1 else p().lfo2
            val lv = reg(if (modSel == 2) L_LFO1 else L_LFO2, LfoView(context, 128))
            lv.set(l().shape)
            padded(card, lv, 8, 8)
            val shapeBtn = chip("Shape  " + Patch.LFO_SHAPES[l().shape] + " ▾", 34) { v ->
                pick(v, Patch.LFO_SHAPES, l().shape) { i ->
                    host.beforeChange()
                    l().shape = i
                    host.changed()
                    lv.set(i)
                    (v as TextView).text = "Shape  " + Patch.LFO_SHAPES[i] + " ▾"
                    host.released()
                }
            }
            shapeBtn.gravity = Gravity.CENTER
            krow(
                card, shapeBtn,
                knob("RATE", 0.05f, 20f, if (modSel == 2) 2f else 4f, { l().rate }, { l().rate = it },
                    { String.format(Locale.US, "%.2f Hz", it) }, log = true, dark = true)
            )
            hintIn(card, "An LFO restarts with every note. Send it somewhere in the MATRIX tab.")
        }
    }

    private fun hintIn(card: LinearLayout, text: String) {
        val t = TextView(context)
        t.text = text
        t.textSize = 11f
        t.setTextColor(0xFF8D99A8.toInt())
        t.setPadding(dp(10), dp(2), dp(10), dp(10))
        card.addView(t)
    }

    // ---- MATRIX tab ----

    private fun matrixInto(col: LinearLayout) {
        fun cap(text: String, w: Float): TextView {
            val t = TextView(context)
            t.text = text
            t.textSize = 10f
            t.typeface = android.graphics.Typeface.DEFAULT_BOLD
            t.letterSpacing = 0.1f
            t.setTextColor(0xFF8D99A8.toInt())
            t.setPadding(dp(4), 0, 0, dp(2))
            t.layoutParams = LinearLayout.LayoutParams(0, WRAP, w)
            return t
        }
        val heads = LinearLayout(context)
        heads.orientation = HORIZONTAL
        heads.addView(cap("SOURCE", 0.9f))
        heads.addView(cap("DESTINATION", 1.15f))
        heads.addView(cap("AMOUNT", 1.15f))
        col.addView(heads, LinearLayout.LayoutParams(MATCH, WRAP).apply { setMargins(dp(3), 0, dp(3), 0) })

        for (j in 0 until 6) {
            fun s(): ModSlot = host.patch().mods[j]
            val srcBtn = chip(Patch.SRC[s().src] + " ▾") { v ->
                pick(v, Patch.SRC, s().src) { i ->
                    host.beforeChange()
                    s().src = i
                    host.changed()
                    (v as TextView).text = Patch.SRC[i] + " ▾"
                    host.released()
                }
            }
            val dstBtn = chip(Patch.DST[s().dst] + " ▾") { v ->
                pick(v, Patch.DST, s().dst) { i ->
                    host.beforeChange()
                    s().dst = i
                    host.changed()
                    (v as TextView).text = Patch.DST[i] + " ▾"
                    host.released()
                }
            }
            srcBtn.setTextColor(C.BLUE)
            dstBtn.setTextColor(C.BLUE)
            val amt = reg(L_MATRIX + j, Param(context, "Amount", -1f, 1f, 0f, spct, C.BLUE, bipolar = true))
            amt.value = s().amt
            amt.onBegin = { host.beforeChange() }
            amt.onChange = { v -> s().amt = v; host.changed() }
            amt.onEnd = { host.released() }
            val r = LinearLayout(context)
            r.orientation = HORIZONTAL
            r.gravity = Gravity.CENTER_VERTICAL
            for ((i, v) in listOf<View>(srcBtn, dstBtn, amt).withIndex()) {
                r.addView(v, LinearLayout.LayoutParams(0, WRAP, floatArrayOf(0.9f, 1.15f, 1.15f)[i]).apply { setMargins(dp(3), dp(3), dp(3), dp(3)) })
            }
            col.addView(r, LinearLayout.LayoutParams(MATCH, WRAP))
        }
        val hint = TextView(context)
        hint.text = "A slot needs a source, a destination and an amount. Positions and warps move by that much of their range, the cutoff by up to 5 octaves, and the pitch by up to 2 octaves."
        hint.textSize = 12f
        hint.setTextColor(C.DIM)
        hint.setPadding(dp(6), dp(10), dp(6), 0)
        col.addView(hint)
    }
}
