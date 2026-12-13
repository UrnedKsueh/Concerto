package com.concerto.app

import android.app.Activity
import android.content.res.ColorStateList
import android.graphics.PorterDuff
import android.graphics.drawable.GradientDrawable
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import java.util.Locale
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

class GVals(private val n: Map<String, Double>, private val t: Map<String, String>) {
    fun num(k: String): Double = n[k] ?: 0.0
    fun int(k: String): Int = num(k).roundToInt()
    fun text(k: String): String = t[k] ?: ""
}

sealed class GP(val key: String, val label: String)

class GSlider(
    key: String, label: String, val min: Double, val max: Double, val def: Double,
    val note: String = "", val decimals: Int = 0, val log: Boolean = false
) : GP(key, label)

class GChoice(key: String, label: String, val items: List<String>, val def: Int = 0, val radio: Boolean = false) : GP(key, label)

class GDuration(
    key: String, label: String, val def: Double, val max: Double = 3600.0,
    val enabled: ((GVals) -> Boolean)? = null, val computed: ((GVals) -> Double)? = null
) : GP(key, label)

class GText(key: String, label: String, val def: String, val help: String = "") : GP(key, label)

class GInfo(key: String, label: String, val show: (GVals) -> String) : GP(key, label)

class GNote(key: String, val text: String) : GP(key, "")

class GenDef(
    val id: String,
    val title: String,
    val params: List<GP>,
    val presets: Boolean = true,
    val clipName: (GVals) -> String,
    val build: (GVals) -> FloatArray
)

object GenMemory {
    val last = HashMap<String, Pair<Map<String, Double>, Map<String, String>>>()
}

/** Plays a generated clip through the speakers so a setting can be heard before it is applied. */
object GenPreview {
    private var track: AudioTrack? = null

    fun playing(): Boolean = track != null

    fun stop() {
        val t = track
        track = null
        if (t == null) return
        try { t.stop() } catch (e: Exception) { }
        t.release()
    }

    fun play(pcm: FloatArray, done: () -> Unit) {
        stop()
        val n = min(pcm.size, SR * 15)
        if (n < 2) { done(); return }
        try {
            val t = AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_FLOAT).setSampleRate(SR).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setBufferSizeInBytes(n * 4)
                .setTransferMode(AudioTrack.MODE_STATIC)
                .build()
            t.write(pcm, 0, n, AudioTrack.WRITE_BLOCKING)
            t.setNotificationMarkerPosition(n - 1)
            t.setPlaybackPositionUpdateListener(object : AudioTrack.OnPlaybackPositionUpdateListener {
                override fun onMarkerReached(a: AudioTrack?) {
                    if (track === a) { stop(); done() }
                }
                override fun onPeriodicNotification(a: AudioTrack?) {}
            })
            track = t
            t.play()
        } catch (e: Exception) {
            stop()
            done()
        }
    }
}

private class MaxScroll(ctx: android.content.Context, val maxH: Int) : ScrollView(ctx) {
    override fun onMeasure(w: Int, h: Int) {
        super.onMeasure(w, View.MeasureSpec.makeMeasureSpec(maxH, View.MeasureSpec.AT_MOST))
    }
}

fun genDur(s: Double): String {
    val x = max(0.0, s)
    val h = (x / 3600).toInt()
    val m = ((x - h * 3600) / 60).toInt()
    val sec = x - h * 3600 - m * 60
    return String.format(Locale.US, "%02dh%02dm%06.3fs", h, m, sec)
}

fun genParseDur(text: String): Double? {
    val t = text.trim().lowercase().replace(" ", "")
    val m = Regex("^(\\d+)h(\\d+)m([\\d.]+)s?$").find(t)
    if (m != null) {
        val s = m.groupValues[3].toDoubleOrNull() ?: return null
        return m.groupValues[1].toDouble() * 3600 + m.groupValues[2].toDouble() * 60 + s
    }
    if (t.contains(':')) {
        var total = 0.0
        for (part in t.split(':')) total = total * 60 + (part.toDoubleOrNull() ?: return null)
        return total
    }
    return t.removeSuffix("s").toDoubleOrNull()
}

private fun genNum(v: Double, dec: Int): String {
    if (dec <= 0) return v.roundToInt().toString()
    return String.format(Locale.US, "%." + dec + "f", v).trimEnd('0').trimEnd('.')
}

private fun genRound(v: Double, dec: Int): Double {
    val k = 10.0.pow(dec)
    return Math.round(v * k) / k
}

fun showGenDialog(act: Activity, def: GenDef, overrides: Map<String, Double> = emptyMap(), onApply: (FloatArray, String) -> Unit) {
    val d = act.resources.displayMetrics.density
    fun dp(v: Int) = (v * d).toInt()
    val vc = dialogContext(act)
    val fg = if (C.light) 0xFF1B1F27.toInt() else 0xFFE8ECF4.toInt()
    val dim = if (C.light) 0xFF5C6577.toInt() else 0xFF9AA3B5.toInt()
    val card = if (C.light) 0x12000000 else 0x14FFFFFF

    val nums = HashMap<String, Double>()
    val texts = HashMap<String, String>()
    val mem = GenMemory.last[def.id]
    fun defaults() {
        for (p in def.params) when (p) {
            is GSlider -> nums[p.key] = p.def
            is GChoice -> nums[p.key] = p.def.toDouble()
            is GDuration -> nums[p.key] = p.def
            is GText -> texts[p.key] = p.def
            else -> {}
        }
    }
    defaults()
    if (mem != null) {
        for ((k, v) in mem.first) if (nums.containsKey(k)) nums[k] = v
        for ((k, v) in mem.second) if (texts.containsKey(k)) texts[k] = v
    }
    for ((k, v) in overrides) nums[k] = v
    fun vals() = GVals(HashMap(nums), HashMap(texts))

    val pulls = ArrayList<() -> Unit>()
    val commits = ArrayList<() -> Unit>()
    val deriveds = ArrayList<() -> Unit>()
    fun derive() { for (f in deriveds) f() }
    var loading = false

    fun lp(w: Int, h: Int, wt: Float = 0f) = LinearLayout.LayoutParams(w, h, wt)
    val wrap = ViewGroup.LayoutParams.WRAP_CONTENT
    val match = ViewGroup.LayoutParams.MATCH_PARENT

    fun label(text: String, top: Int = 10) = TextView(vc).apply {
        this.text = text
        textSize = 13f
        setTextColor(fg)
        setPadding(0, dp(top), 0, dp(2))
    }

    fun small(text: String) = TextView(vc).apply {
        this.text = text
        textSize = 11f
        setTextColor(dim)
    }

    fun numberBox(): EditText = EditText(vc).apply {
        setSingleLine()
        textSize = 14f
        setTextColor(fg)
        inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL or InputType.TYPE_NUMBER_FLAG_SIGNED
        imeOptions = EditorInfo.IME_ACTION_DONE
        setSelectAllOnFocus(true)
    }

    val col = LinearLayout(vc).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16), dp(2), dp(16), dp(8))
    }

    for (p in def.params) {
        when (p) {
            is GSlider -> {
                col.addView(label(p.label))
                val row = LinearLayout(vc).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
                val seek = SeekBar(vc).apply {
                    max = 1000
                    progressTintList = ColorStateList.valueOf(C.ACC)
                    thumbTintList = ColorStateList.valueOf(C.ACC)
                }
                val box = numberBox()
                row.addView(seek, lp(0, wrap, 1f))
                row.addView(box, lp(dp(92), wrap))
                col.addView(row)
                if (p.note.isNotEmpty()) col.addView(small(p.note))
                fun toProg(v: Double): Int {
                    val x = v.coerceIn(p.min, p.max)
                    val u = if (p.log) ln(x / p.min) / ln(p.max / p.min) else (x - p.min) / (p.max - p.min)
                    return (u * 1000).roundToInt().coerceIn(0, 1000)
                }
                fun fromProg(g: Int): Double {
                    val u = g / 1000.0
                    return if (p.log) p.min * (p.max / p.min).pow(u) else p.min + (p.max - p.min) * u
                }
                pulls.add {
                    val v = nums[p.key] ?: p.def
                    box.setText(genNum(v, p.decimals))
                    seek.progress = toProg(v)
                }
                seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, g: Int, fromUser: Boolean) {
                        if (!fromUser || loading) return
                        val v = genRound(fromProg(g), p.decimals).coerceIn(p.min, p.max)
                        nums[p.key] = v
                        box.setText(genNum(v, p.decimals))
                        derive()
                    }
                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar?) {}
                })
                val commit = {
                    val t = box.text.toString().replace(Regex("[^0-9.\\-]"), "")
                    val x = t.toDoubleOrNull()
                    val v = genRound((x ?: nums[p.key] ?: p.def).coerceIn(p.min, p.max), p.decimals)
                    nums[p.key] = v
                    box.setText(genNum(v, p.decimals))
                    seek.progress = toProg(v)
                    derive()
                }
                commits.add(commit)
                box.setOnEditorActionListener { _, _, _ -> commit(); box.clearFocus(); false }
                box.setOnFocusChangeListener { _, has -> if (!has && !loading) commit() }
            }
            is GChoice -> {
                col.addView(label(p.label))
                if (p.radio) {
                    val g = RadioGroup(vc).apply { orientation = RadioGroup.HORIZONTAL }
                    val ids = ArrayList<Int>()
                    for (name in p.items) {
                        val rb = RadioButton(vc).apply {
                            text = name
                            id = View.generateViewId()
                            setTextColor(fg)
                            buttonTintList = ColorStateList.valueOf(C.ACC)
                        }
                        ids.add(rb.id)
                        g.addView(rb, lp(wrap, wrap).apply { rightMargin = dp(16) })
                    }
                    col.addView(g)
                    pulls.add { g.check(ids[(nums[p.key] ?: 0.0).toInt().coerceIn(0, ids.size - 1)]) }
                    g.setOnCheckedChangeListener { _, id ->
                        if (loading) return@setOnCheckedChangeListener
                        nums[p.key] = ids.indexOf(id).coerceAtLeast(0).toDouble()
                        derive()
                    }
                } else {
                    val sp = Spinner(vc)
                    sp.adapter = ArrayAdapter(vc, android.R.layout.simple_spinner_dropdown_item, p.items)
                    col.addView(sp, lp(match, wrap))
                    pulls.add { sp.setSelection((nums[p.key] ?: 0.0).toInt().coerceIn(0, p.items.size - 1)) }
                    sp.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                        override fun onItemSelected(a: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                            if (loading) return
                            nums[p.key] = pos.toDouble()
                            derive()
                        }
                        override fun onNothingSelected(a: AdapterView<*>?) {}
                    }
                }
            }
            is GDuration -> {
                col.addView(label(p.label))
                val et = EditText(vc).apply {
                    setSingleLine()
                    textSize = 15f
                    setTextColor(fg)
                    letterSpacing = 0.12f
                    typeface = android.graphics.Typeface.MONOSPACE
                    inputType = InputType.TYPE_CLASS_TEXT
                    imeOptions = EditorInfo.IME_ACTION_DONE
                    setSelectAllOnFocus(true)
                }
                col.addView(et, lp(match, wrap))
                pulls.add { et.setText(genDur(nums[p.key] ?: p.def)) }
                val commit = {
                    val en = p.enabled?.invoke(vals()) ?: true
                    if (en) {
                        val x = genParseDur(et.text.toString()) ?: nums[p.key] ?: p.def
                        val v = x.coerceIn(0.0, p.max)
                        nums[p.key] = v
                        et.setText(genDur(v))
                    }
                    derive()
                }
                commits.add(commit)
                et.setOnEditorActionListener { _, _, _ -> commit(); et.clearFocus(); false }
                et.setOnFocusChangeListener { _, has -> if (!has && !loading) commit() }
                deriveds.add {
                    val en = p.enabled?.invoke(vals()) ?: true
                    et.isEnabled = en
                    et.alpha = if (en) 1f else 0.5f
                    if (!en && p.computed != null) et.setText(genDur(p.computed.invoke(vals())))
                    else if (en && !et.hasFocus()) et.setText(genDur(nums[p.key] ?: p.def))
                }
            }
            is GText -> {
                col.addView(label(p.label))
                val et = EditText(vc).apply {
                    setSingleLine()
                    textSize = 15f
                    setTextColor(fg)
                    inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                }
                col.addView(et, lp(match, wrap))
                if (p.help.isNotEmpty()) col.addView(small(p.help).apply { setPadding(0, dp(4), 0, 0) })
                pulls.add { et.setText(texts[p.key] ?: p.def) }
                et.addTextChangedListener(object : TextWatcher {
                    override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                    override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                    override fun afterTextChanged(s: Editable?) {
                        if (loading) return
                        texts[p.key] = s?.toString() ?: ""
                        derive()
                    }
                })
            }
            is GInfo -> {
                val row = LinearLayout(vc).apply {
                    orientation = LinearLayout.HORIZONTAL
                    setPadding(dp(12), dp(8), dp(12), dp(8))
                    background = GradientDrawable().apply { setColor(card); cornerRadius = dp(8).toFloat() }
                }
                val a = TextView(vc).apply { text = p.label; textSize = 13f; setTextColor(dim) }
                val b = TextView(vc).apply { textSize = 13f; setTextColor(fg); gravity = Gravity.END }
                row.addView(a, lp(0, wrap, 1f))
                row.addView(b, lp(wrap, wrap))
                col.addView(row, lp(match, wrap).apply { topMargin = dp(8) })
                deriveds.add { b.text = p.show(vals()) }
            }
            is GNote -> {
                col.addView(small(p.text).apply { setPadding(0, dp(10), 0, 0) })
            }
        }
    }

    val root = LinearLayout(vc).apply { orientation = LinearLayout.VERTICAL }

    val head = LinearLayout(vc).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(18), dp(12), dp(8), dp(4))
    }
    head.addView(TextView(vc).apply {
        text = def.title
        textSize = 18f
        setTextColor(fg)
    }, lp(0, wrap, 1f))

    fun iconBtn(res: Int, tip: String, onClick: () -> Unit) = ImageButton(vc).apply {
        setImageResource(res)
        setColorFilter(fg, PorterDuff.Mode.SRC_IN)
        background = GradientDrawable().apply { setColor(card); cornerRadius = dp(8).toFloat() }
        contentDescription = tip
        setPadding(dp(8), dp(8), dp(8), dp(8))
        scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
        setOnClickListener { onClick() }
    }

    val dlg = dlgBuilder(act).setView(root).create()
    head.addView(iconBtn(R.drawable.ic_x, "Close") { dlg.dismiss() }, lp(dp(36), dp(36)))
    root.addView(head, lp(match, wrap))

    val key = "gen_" + def.id
    fun numericKeys(): List<GP> = def.params.filter { it is GSlider || it is GChoice || it is GDuration }

    fun loadAll() {
        loading = true
        for (f in pulls) f()
        loading = false
        derive()
    }

    if (def.presets) {
        val bar = LinearLayout(vc).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(4), dp(16), dp(4))
        }
        val presetSpin = Spinner(vc)
        var names: List<String> = emptyList()
        var presetLoading = false
        fun refreshPresets(select: String? = null) {
            val list = FxPresets.list(act, key)
            names = list.map { it.first }
            presetLoading = true
            presetSpin.adapter = ArrayAdapter(vc, android.R.layout.simple_spinner_dropdown_item, listOf("Select preset") + names)
            presetSpin.setSelection(if (select != null) names.indexOf(select) + 1 else 0)
            presetLoading = false
        }
        refreshPresets()
        presetSpin.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(a: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                if (presetLoading || pos == 0) return
                val saved = FxPresets.list(act, key).firstOrNull { it.first == names[pos - 1] } ?: return
                val ks = numericKeys()
                for ((i, p) in ks.withIndex()) if (i < saved.second.size) nums[p.key] = saved.second[i].toDouble()
                loadAll()
            }
            override fun onNothingSelected(a: AdapterView<*>?) {}
        }
        bar.addView(presetSpin, lp(0, wrap, 1f))
        fun resetAll() {
            val keep = HashMap(texts)
            defaults()
            for ((k, v) in keep) texts[k] = v
            loadAll()
            presetLoading = true
            presetSpin.setSelection(0)
            presetLoading = false
        }
        fun savePreset() {
            commits.forEach { it() }
            val et = EditText(vc).apply { setSingleLine(); hint = "Preset name"; setTextColor(fg) }
            dlgBuilder(act).setTitle("Save preset").setView(et)
                .setPositiveButton("Save") { _, _ ->
                    val n = et.text.toString().trim()
                    if (n.isEmpty()) return@setPositiveButton
                    FxPresets.save(act, key, n, FloatArray(numericKeys().size) { (nums[numericKeys()[it].key] ?: 0.0).toFloat() })
                    refreshPresets(n)
                }
                .setNegativeButton("Cancel", null)
                .show()
        }
        fun deletePreset() {
            val pos = presetSpin.selectedItemPosition
            if (pos == 0) { Toast.makeText(act, "Choose a preset to delete.", Toast.LENGTH_SHORT).show(); return }
            FxPresets.delete(act, key, names[pos - 1])
            refreshPresets()
        }
        bar.addView(iconBtn(R.drawable.ic_save, "Save preset") { savePreset() }, lp(dp(38), dp(38)).apply { leftMargin = dp(6) })
        bar.addView(iconBtn(R.drawable.ic_reset, "Reset") { resetAll() }, lp(dp(38), dp(38)).apply { leftMargin = dp(6) })
        bar.addView(iconBtn(R.drawable.ic_trash, "Delete preset") { deletePreset() }, lp(dp(38), dp(38)).apply { leftMargin = dp(6) })
        val more = iconBtn(R.drawable.ic_more, "More") {}
        more.setOnClickListener {
            val pm = PopupMenu(vc, more)
            pm.menu.add("Reset to defaults")
            pm.menu.add("Delete all my presets")
            pm.setOnMenuItemClickListener { m ->
                if (m.title == "Reset to defaults") resetAll()
                else { for (n in names) FxPresets.delete(act, key, n); refreshPresets() }
                true
            }
            pm.show()
        }
        bar.addView(more, lp(dp(38), dp(38)).apply { leftMargin = dp(6) })
        root.addView(bar, lp(match, wrap))
    }

    val maxH = (act.resources.displayMetrics.heightPixels * 0.5).toInt()
    root.addView(MaxScroll(vc, maxH).apply { addView(col) }, lp(match, wrap))

    val buttons = LinearLayout(vc).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(12), dp(4), dp(12), dp(12))
    }
    fun flat(text: String) = Button(vc, null, android.R.attr.borderlessButtonStyle).apply {
        this.text = text
        isAllCaps = false
        setTextColor(fg)
    }
    val preview = flat("Preview")
    val apply = Button(vc).apply {
        text = "Apply"
        isAllCaps = false
        setTextColor(0xFFFFFFFF.toInt())
        backgroundTintList = ColorStateList.valueOf(C.ACC)
    }
    val cancel = flat("Cancel")
    buttons.addView(preview, lp(wrap, wrap))
    buttons.addView(View(vc), lp(0, 1, 1f))
    buttons.addView(apply, lp(wrap, wrap))
    buttons.addView(cancel, lp(wrap, wrap).apply { leftMargin = dp(8) })
    root.addView(buttons, lp(match, wrap))

    fun generate(done: (FloatArray?) -> Unit) {
        commits.forEach { it() }
        val v = vals()
        GenMemory.last[def.id] = HashMap(nums) to HashMap(texts)
        Thread {
            val pcm = try { def.build(v) } catch (e: Throwable) { null }
            act.runOnUiThread { done(pcm) }
        }.start()
    }

    preview.setOnClickListener {
        if (GenPreview.playing()) {
            GenPreview.stop()
            preview.text = "Preview"
            return@setOnClickListener
        }
        preview.isEnabled = false
        generate { pcm ->
            preview.isEnabled = true
            if (pcm == null || pcm.isEmpty()) {
                Toast.makeText(act, "Nothing to play. Check the settings.", Toast.LENGTH_SHORT).show()
            } else if (dlg.isShowing) {
                preview.text = "Stop"
                GenPreview.play(pcm) { preview.text = "Preview" }
            }
        }
    }
    apply.setOnClickListener {
        GenPreview.stop()
        apply.isEnabled = false
        generate { pcm ->
            apply.isEnabled = true
            if (pcm == null) {
                Toast.makeText(act, "That is too long to generate. Try a shorter duration.", Toast.LENGTH_LONG).show()
            } else if (pcm.isEmpty()) {
                Toast.makeText(act, "Nothing to generate. Check the settings.", Toast.LENGTH_SHORT).show()
            } else {
                dlg.dismiss()
                onApply(pcm, def.clipName(vals()))
            }
        }
    }
    cancel.setOnClickListener { dlg.dismiss() }
    dlg.setOnDismissListener { GenPreview.stop() }

    loadAll()
    dlg.show()
    dlg.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
}

object GenDefs {
    private val WAVES = listOf("Sine", "Square", "Sawtooth", "Square (no alias)")
    private val NOISES = listOf("White", "Pink", "Brownian")

    private fun amp(key: String = "amp", label: String = "Level (0-1)") =
        GSlider(key, label, 0.0, 1.0, 0.8, decimals = 2)

    val TONE = GenDef(
        "tone", "Tone",
        listOf(
            GChoice("wave", "Waveform", WAVES),
            GSlider("hz", "Frequency (Hz)", 1.0, 20000.0, 440.0, decimals = 2, log = true),
            amp(),
            GDuration("dur", "Duration", 30.0)
        ),
        clipName = { "Tone" }
    ) { v -> Gen.tone(v.int("wave"), v.num("hz"), v.num("amp"), v.num("dur")) }

    val SWEEP = GenDef(
        "sweep", "Sweep",
        listOf(
            GChoice("wave", "Waveform", WAVES),
            GChoice("sweep", "Sweep curve", listOf("Linear", "Logarithmic"), radio = true),
            GSlider("f0", "From (Hz)", 1.0, 20000.0, 440.0, decimals = 2, log = true),
            GSlider("f1", "To (Hz)", 1.0, 20000.0, 1320.0, decimals = 2, log = true),
            GSlider("a0", "Level at start (0-1)", 0.0, 1.0, 0.8, decimals = 2),
            GSlider("a1", "Level at end (0-1)", 0.0, 1.0, 0.1, decimals = 2),
            GDuration("dur", "Duration", 30.0)
        ),
        clipName = { "Sweep" }
    ) { v ->
        Gen.sweep(v.int("wave"), v.num("f0"), v.num("f1"), v.num("a0"), v.num("a1"), v.num("dur"), v.int("sweep") == 1)
    }

    val KEYPAD = GenDef(
        "keypad", "Keypad tones",
        listOf(
            GText("seq", "Keys to play", "concerto", "Type the keys to play: digits 0-9, letters (phone keypad layout), * and #. Every key becomes one tone."),
            amp(label = "Level (0-1)"),
            GDuration("dur", "Duration", 30.0),
            GSlider("ratio", "Tone share of each slot", 0.0, 1000.0, 550.0, note = "0 - 1000"),
            GInfo("duty", "Tone share") { v -> String.format(Locale.US, "%.1f%%", v.num("ratio") / 10.0) },
            GInfo("tone", "Length of each tone") { v ->
                val n = Gen.keypadKeys(v.text("seq")).length
                Math.round(Gen.keypadTimes(n, v.num("dur"), v.num("ratio") / 1000.0).first).toString() + " ms"
            },
            GInfo("sil", "Gap between tones") { v ->
                val n = Gen.keypadKeys(v.text("seq")).length
                Math.round(Gen.keypadTimes(n, v.num("dur"), v.num("ratio") / 1000.0).second).toString() + " ms"
            }
        ),
        clipName = { "Keypad tones" }
    ) { v -> Gen.keypad(v.text("seq"), v.num("amp"), v.num("dur"), v.num("ratio") / 1000.0) }

    val NOISE = GenDef(
        "noise", "Noise",
        listOf(
            GChoice("type", "Type", NOISES),
            amp(),
            GDuration("dur", "Duration", 30.0)
        ),
        clipName = { v -> NOISES[v.int("type").coerceIn(0, 2)] + " noise" }
    ) { v -> Gen.noise(v.int("type").coerceIn(0, 2), v.num("amp"), v.num("dur")) }

    val SILENCE = GenDef(
        "silence", "Silence",
        listOf(GDuration("dur", "Duration:", 30.0)),
        presets = false,
        clipName = { "Silence" }
    ) { v -> Gen.silence(v.num("dur")) }

    val PLUCK = GenDef(
        "pluck", "Plucked string",
        listOf(
            GSlider("midi", "Note (MIDI number)", 0.0, 127.0, 60.0),
            GChoice("fade", "Tail", listOf("Cut off", "Fade away")),
            GDuration("dur", "Length (up to 60 s)", 1.0, max = 60.0)
        ),
        clipName = { "Plucked string" }
    ) { v -> Gen.pluck(v.num("midi"), max(0.05, v.num("dur")), v.int("fade") == 1, 0.5) }

    val CLICKS = GenDef(
        "clicks", "Click pattern",
        listOf(
            GSlider("bpm", "Speed (BPM)", 30.0, 300.0, 120.0, note = "30 to 300"),
            GSlider("beats", "Beats per bar", 1.0, 20.0, 4.0, note = "1 to 20"),
            GSlider("swing", "Swing", -1.0, 1.0, 0.0, note = "-1 to 1", decimals = 2),
            GNote("hint", "Leave Bars at 0 to use the length below instead."),
            GSlider("bars", "Bars", 0.0, 1000.0, 16.0, note = "0 to 1000"),
            GDuration("dur", "Length", 30.0,
                enabled = { v -> v.int("bars") == 0 },
                computed = { v -> v.int("bars") * v.int("beats") * 60.0 / v.num("bpm") }),
            GDuration("offset", "Delay before first click", 0.0, max = 600.0)
        ),
        clipName = { "Clicks" }
    ) { v ->
        Gen.rhythm(v.num("bpm"), v.int("beats").coerceAtLeast(1), v.int("bars"), max(0.05, v.num("dur")), v.num("swing"), v.num("offset"), 0.8)
    }

    val LAYERED = GenDef(
        "layered", "Layered drum",
        listOf(
            GSlider("freq", "Pitch (Hz)", 10.0, 2000.0, 100.0, log = true),
            GSlider("decay", "Ring time (s)", 0.1, 30.0, 2.0, decimals = 1),
            GSlider("cf", "Noise centre (Hz)", 20.0, 20000.0, 500.0, log = true),
            GSlider("bw", "Noise width (Hz)", 1.0, 10000.0, 400.0, log = true),
            GSlider("mix", "Noise mix (%)", 0.0, 100.0, 25.0),
            amp("amp", "Level (0-1)")
        ),
        clipName = { "Drum" }
    ) { v -> Gen.layered(v.num("freq"), v.num("decay"), v.num("cf"), v.num("bw"), v.num("mix"), v.num("amp")) }

    val ALL = listOf(SWEEP, KEYPAD, NOISE, SILENCE, TONE, PLUCK, CLICKS, LAYERED)
}
