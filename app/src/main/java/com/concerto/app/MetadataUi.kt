package com.concerto.app

import android.app.Activity
import android.content.Context
import android.view.Gravity
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import org.json.JSONObject

/** The tags of the Track tags and the WAV INFO chunk ids they are written under. */
object MetaTags {
    val DEFAULT = listOf("Track title", "Artist name", "Album title", "Track number", "Year", "Comments")
    val INFO = linkedMapOf(
        "Track title" to "INAM", "Artist name" to "IART", "Album title" to "IPRD",
        "Track number" to "ITRK", "Year" to "ICRD", "Genre" to "IGNR", "Comments" to "ICMT"
    )
    /** Names used by earlier versions, kept so old projects still show their tags. */
    private val LEGACY = mapOf("Title" to "Track title", "Artist" to "Artist name", "Album" to "Album title")

    fun normalize(m: Map<String, String>): LinkedHashMap<String, String> {
        val out = LinkedHashMap<String, String>()
        for ((k, v) in m) {
            val nk = LEGACY[k] ?: k
            if (k in LEGACY && m.containsKey(nk)) continue
            out[nk] = v
        }
        return out
    }

    fun title(m: Map<String, String>): String = normalize(m)["Track title"] ?: ""
}

/** Metadata templates: named sets of tags, plus one default that new projects start with. */
class MetaTemplates(ctx: Context) {
    private val sp = ctx.getSharedPreferences("metatemplates", Context.MODE_PRIVATE)

    companion object {
        const val DEFAULT_LABEL = "Default template"
    }

    fun names(): List<String> {
        val l = ArrayList<String>()
        if (sp.contains("default")) l.add(DEFAULT_LABEL)
        l.addAll(sp.all.keys.filter { it.startsWith("t:") }.map { it.substring(2) }.sorted())
        return l
    }

    private fun parse(raw: String?): LinkedHashMap<String, String>? {
        if (raw == null) return null
        return try {
            val o = JSONObject(raw)
            val m = LinkedHashMap<String, String>()
            for (k in o.keys()) m[k] = o.optString(k, "")
            m
        } catch (e: Exception) {
            null
        }
    }

    private fun toJson(m: Map<String, String>): String {
        val o = JSONObject()
        for ((k, v) in m) o.put(k, v)
        return o.toString()
    }

    fun load(name: String): LinkedHashMap<String, String>? =
        parse(sp.getString(if (name == DEFAULT_LABEL) "default" else "t:$name", null))

    fun save(name: String, m: Map<String, String>) {
        sp.edit().putString("t:$name", toJson(m)).apply()
    }

    fun setDefault(m: Map<String, String>) {
        sp.edit().putString("default", toJson(m)).apply()
    }

    fun default(): LinkedHashMap<String, String>? = parse(sp.getString("default", null))
}

private fun toast(ctx: Context, msg: String) = Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show()

/** A one-line text prompt. onOk gets the trimmed text. */
private fun askText(act: Activity, title: String, hint: String, start: String, ok: String, onOk: (String) -> Unit) {
    val dc = dialogContext(act)
    val d = act.resources.displayMetrics.density
    val et = EditText(dc).apply {
        setSingleLine()
        setText(start)
        setSelection(text.length)
        this.hint = hint
    }
    val box = LinearLayout(dc).apply {
        setPadding((20 * d).toInt(), (8 * d).toInt(), (20 * d).toInt(), 0)
        addView(et, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }
    dlgBuilder(act).setTitle(title).setView(box)
        .setPositiveButton(ok) { _, _ -> onOk(et.text.toString().trim()) }
        .setNegativeButton("Cancel", null)
        .show()
}

/**
 * The Track tags: a Tag and Value list with Load template, Save template, Set as default, Delete and Add tag,
 * and Apply and Close. Apply writes the tags to the project; Close leaves the dialog without applying.
 */
fun showMetadataEditor(act: Activity, project: Project, onApplied: () -> Unit) {
    val dc = dialogContext(act)
    val d = act.resources.displayMetrics.density
    fun dp(v: Int) = (v * d).toInt()
    val tpl = MetaTemplates(act)
    val tags = LinkedHashMap<String, String>()
    fun fill(src: Map<String, String>) {
        tags.clear()
        val n = MetaTags.normalize(src)
        for (k in MetaTags.DEFAULT) tags[k] = n[k] ?: ""
        for ((k, v) in n) if (k !in tags) tags[k] = v
    }
    fill(project.meta)
    val edits = LinkedHashMap<String, EditText>()
    var sel: String? = null
    val list = LinearLayout(dc).apply { orientation = LinearLayout.VERTICAL }
    val scroll = ScrollView(dc).apply { addView(list) }
    lateinit var delBtn: Button
    fun updDel() {
        delBtn.isEnabled = sel != null
        delBtn.alpha = if (sel != null) 1f else 0.4f
    }
    fun sync() {
        for ((k, e) in edits) tags[k] = e.text.toString()
    }
    fun rebuild() {
        list.removeAllViews()
        edits.clear()
        sel = null
        val labels = HashMap<String, TextView>()
        for ((k, v) in tags) {
            val row = LinearLayout(dc).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val lab = TextView(dc).apply {
                text = k
                textSize = 14f
                setPadding(dp(8), dp(12), dp(8), dp(12))
            }
            val et = EditText(dc).apply {
                setText(v)
                setSingleLine()
                textSize = 14f
            }
            labels[k] = lab
            fun mark() {
                sel = k
                for ((n, l) in labels) l.setBackgroundColor(if (n == k) ((C.ACC and 0x00FFFFFF) or 0x33000000) else 0)
                updDel()
            }
            lab.setOnClickListener { mark() }
            et.setOnFocusChangeListener { _, focused -> if (focused) mark() }
            edits[k] = et
            row.addView(lab, LinearLayout.LayoutParams(dp(112), ViewGroup.LayoutParams.WRAP_CONTENT))
            row.addView(et, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            list.addView(row)
        }
        updDel()
    }

    fun btn(label: String, onClick: () -> Unit) = Button(dc).apply {
        text = label
        isAllCaps = false
        textSize = 13f
        setOnClickListener { onClick() }
    }

    val bar = LinearLayout(dc).apply { orientation = LinearLayout.HORIZONTAL }
    bar.addView(btn("Load template") {
        val names = tpl.names()
        if (names.isEmpty()) {
            toast(act, "No saved templates yet.")
        } else {
            dlgBuilder(act).setTitle("Load template")
                .setItems(names.toTypedArray()) { _, i ->
                    val m = tpl.load(names[i])
                    if (m == null) {
                        toast(act, "Couldn’t load that template.")
                    } else {
                        sync()
                        fill(m)
                        rebuild()
                    }
                }
                .setNegativeButton("Cancel", null)
                .show()
        }
    })
    bar.addView(btn("Save template") {
        askText(act, "Save template", "Template name", "", "Save") { name ->
            when {
                name.isEmpty() -> toast(act, "Type a name first.")
                name == MetaTemplates.DEFAULT_LABEL -> toast(act, "Choose another name.")
                else -> {
                    sync()
                    tpl.save(name, tags)
                    toast(act, "Template saved")
                }
            }
        }
    })
    bar.addView(btn("Set as default") {
        sync()
        tpl.setDefault(tags)
        toast(act, "New projects will start with these tags.")
    })
    delBtn = btn("Delete") {
        val k = sel
        if (k != null) {
            sync()
            tags.remove(k)
            rebuild()
        }
    }
    bar.addView(delBtn)
    bar.addView(btn("Add tag") {
        askText(act, "Add tag", "Tag name", "", "Add") { name ->
            when {
                name.isEmpty() -> toast(act, "Type a name first.")
                tags.containsKey(name) -> toast(act, "That tag is already in the list.")
                else -> {
                    sync()
                    tags[name] = ""
                    rebuild()
                    edits[name]?.requestFocus()
                    scroll.post { scroll.fullScroll(ScrollView.FOCUS_DOWN) }
                }
            }
        }
    })
    val barScroll = HorizontalScrollView(dc).apply {
        isHorizontalScrollBarEnabled = false
        addView(bar)
    }

    val head = LinearLayout(dc).apply {
        orientation = LinearLayout.HORIZONTAL
        setPadding(dp(8), dp(6), dp(8), dp(6))
        addView(TextView(dc).apply { text = "Tag"; textSize = 12f; alpha = 0.7f }, LinearLayout.LayoutParams(dp(112), ViewGroup.LayoutParams.WRAP_CONTENT))
        addView(TextView(dc).apply { text = "Value"; textSize = 12f; alpha = 0.7f }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
    }

    val root = LinearLayout(dc).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(12), dp(4), dp(12), 0)
        addView(barScroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        addView(head)
        val h = minOf(dp(320), (act.resources.displayMetrics.heightPixels * 0.42f).toInt())
        addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, h))
    }
    rebuild()

    val dialog = dlgBuilder(act).setTitle("Track tags").setView(root)
        .setPositiveButton("Apply", null)
        .setNegativeButton("Close", null)
        .create()
    dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
    dialog.show()
    // Apply keeps the editor open.
    dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
        sync()
        val keep = HashSet<String>()
        for ((k, v) in tags) {
            val t = v.trim()
            if (t.isNotEmpty()) {
                project.meta[k] = t
                keep.add(k)
            }
        }
        for (k in project.meta.keys.toList()) if (k !in keep) project.meta.remove(k)
        onApplied()
        toast(act, "Metadata applied")
    }
}

/** The Share audio dialog: a Track title for the shared file, then Share or Cancel. */
fun showShareDialog(act: Activity, defaultTitle: String, onShare: (String) -> Unit) {
    val dc = dialogContext(act)
    val d = act.resources.displayMetrics.density
    fun dp(v: Int) = (v * d).toInt()
    val et = EditText(dc).apply {
        setSingleLine()
        setText(defaultTitle)
        setSelection(text.length)
    }
    val col = LinearLayout(dc).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(20), dp(8), dp(20), 0)
        addView(TextView(dc).apply { text = "Track title"; textSize = 13f })
        addView(et, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }
    dlgBuilder(act).setTitle("Share audio").setView(col)
        .setPositiveButton("Share") { _, _ ->
            val t = et.text.toString().trim()
            onShare(if (t.isEmpty()) defaultTitle else t)
        }
        .setNegativeButton("Cancel", null)
        .show()
}
