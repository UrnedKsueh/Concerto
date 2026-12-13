package com.concerto.app.stepseq

import android.app.Activity
import android.app.AlertDialog
import android.app.Dialog
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.BaseAdapter
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView

/**
 * The Add channel browser. Built-in 808 sounds on top, then the folders the user added.
 * Tap a row to hear it, tap the plus to add it as a channel.
 */
class Browser(
    private val act: Activity,
    private val onAddDrum: (Int) -> Unit,
    private val onAddSample: (String, String) -> Unit,
    private val onPickFolder: () -> Unit,
    private val addedKey: (String) -> Boolean
) {
    private class Row(
        val type: Int,
        val title: String,
        val sub: String = "",
        val key: String = "",
        val kind: Int = 0,
        val folder: Folders.Folder? = null,
        val entry: Folders.Entry? = null
    )

    private val H = 0
    private val DRUM = 1
    private val FOLDER = 2
    private val DIR = 3
    private val FILE = 4
    private val PICK = 5
    private val EMPTY = 6

    private val d = act.resources.displayMetrics.density
    private fun dp(v: Int) = (v * d).toInt()

    private lateinit var dialog: Dialog
    private lateinit var list: ListView
    private lateinit var titleView: TextView
    private lateinit var backBtn: IconButton
    private var rows: List<Row> = emptyList()
    private val added = HashSet<String>()
    private var tree: Folders.Folder? = null
    private val trail = ArrayList<Pair<String, String>>()
    private var token = 0
    private var playing = ""

    private fun dpf(v: Int) = v * d

    fun show() {
        dialog = Dialog(act)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val card = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply { setColor(C.RACKBG); cornerRadius = dpf(14); setStroke(dp(1), C.EDGE) }
        }
        val top = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(10), dp(10), dp(6))
        }
        backBtn = IconButton(act, Ic.BACK).apply { setOnClickListener { goUp() } }
        top.addView(backBtn, LinearLayout.LayoutParams(dp(36), dp(36)).apply { marginEnd = dp(8) })
        titleView = TextView(act).apply {
            textSize = 17f
            setTextColor(C.TEXT)
            typeface = Typeface.DEFAULT_BOLD
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        top.addView(titleView, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        top.addView(IconButton(act, Ic.CLOSE).apply { setOnClickListener { dialog.dismiss() } }, LinearLayout.LayoutParams(dp(36), dp(36)))
        card.addView(top)

        list = ListView(act).apply {
            divider = null
            selector = ColorDrawable(Color.TRANSPARENT)
            setPadding(dp(10), dp(2), dp(10), dp(10))
            clipToPadding = false
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        card.addView(list, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        val m = act.resources.displayMetrics
        val vis = android.graphics.Rect()
        act.window.decorView.getWindowVisibleDisplayFrame(vis)
        val availH = if (vis.height() > 0) vis.height() else m.heightPixels
        val dw = minOf(dp(520), (m.widthPixels * 0.94f).toInt())
        val dh = (availH * 0.78f).toInt()
        dialog.setContentView(card, ViewGroup.LayoutParams(dw, dh))
        dialog.setOnDismissListener { token++ }
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout(dw, dh)
            setGravity(Gravity.CENTER)
            setDimAmount(0.6f)
        }
        showRoot()
        dialog.show()
    }

    fun isShowing(): Boolean = ::dialog.isInitialized && dialog.isShowing

    fun refreshFolders() {
        if (!isShowing()) return
        if (tree == null) showRoot()
    }

    private fun goUp() {
        if (trail.size > 1) {
            trail.removeAt(trail.size - 1)
            loadDir()
        } else {
            tree = null
            trail.clear()
            showRoot()
        }
    }

    private fun showRoot() {
        token++
        tree = null
        trail.clear()
        titleView.text = "Add channel"
        backBtn.visibility = View.GONE
        val r = ArrayList<Row>()
        r.add(Row(H, "Built-in"))
        for ((i, n) in KIND_NAMES.withIndex()) r.add(Row(DRUM, n, "", "drum:$i", i))
        r.add(Row(H, "Your sounds"))
        r.add(Row(PICK, "Add folder from files"))
        val fs = Folders.list(act)
        if (fs.isEmpty()) r.add(Row(EMPTY, "No folders yet.", "Add a folder to browse and import audio."))
        for (f in fs) r.add(Row(FOLDER, f.name, "", "", 0, f))
        setRows(r)
    }

    private fun openFolder(f: Folders.Folder) {
        tree = f
        trail.clear()
        trail.add(f.name to Folders.rootDocId(f.uri))
        loadDir()
    }

    private fun loadDir() {
        val f = tree ?: return
        val cur = trail.last()
        titleView.text = cur.first
        backBtn.visibility = View.VISIBLE
        val my = ++token
        setRows(listOf(Row(EMPTY, "Loading...")))
        Thread {
            val kids = Folders.children(act, f.uri, cur.second)
            act.runOnUiThread {
                if (my != token || !isShowing()) return@runOnUiThread
                val r = ArrayList<Row>()
                for (e in kids) r.add(if (e.isDir) Row(DIR, e.name, "", "", 0, null, e) else Row(FILE, Folders.cleanName(e.name), "", e.uri, 0, null, e))
                if (r.isEmpty()) r.add(Row(EMPTY, "No audio here.", "Wav, mp3, ogg, flac and m4a files show up."))
                setRows(r)
            }
        }.start()
    }

    private fun setRows(r: List<Row>) {
        rows = r
        if (list.adapter == null) list.adapter = Adapter() else (list.adapter as Adapter).notifyDataSetChanged()
        list.setSelection(0)
    }

    private fun preview(key: String, drum: Int) {
        playing = key
        (list.adapter as? Adapter)?.notifyDataSetChanged()
        Thread {
            val r = if (key.startsWith("drum:")) {
                Synth.preview(Channel(KIND_NAMES[drum], drum, 0.9f), ROOT)
            } else {
                SampleLib.get(key)?.let { Synth.clip(it) }
            }
            if (r == null || r.l.isEmpty()) {
                act.runOnUiThread { android.widget.Toast.makeText(act, "Could not read that file.", android.widget.Toast.LENGTH_SHORT).show() }
            } else Player.oneShot(r)
        }.start()
    }

    private fun addRow(r: Row) {
        added.add(r.key)
        if (r.type == DRUM) onAddDrum(r.kind) else onAddSample(r.key, r.title)
        (list.adapter as? Adapter)?.notifyDataSetChanged()
    }

    private fun folderMenu(f: Folders.Folder) {
        AlertDialog.Builder(act).setTitle(f.name)
            .setItems(arrayOf("Remove folder")) { _, _ ->
                Folders.remove(act, f)
                showRoot()
            }.show()
    }

    private inner class Adapter : BaseAdapter() {
        override fun getCount() = rows.size
        override fun getItem(i: Int): Any = rows[i]
        override fun getItemId(i: Int) = i.toLong()
        override fun getViewTypeCount() = 7
        override fun getItemViewType(i: Int) = rows[i].type
        override fun isEnabled(i: Int) = rows[i].type != H && rows[i].type != EMPTY

        override fun getView(i: Int, old: View?, parent: ViewGroup): View {
            val r = rows[i]
            return when (r.type) {
                H -> header(r, old)
                EMPTY -> empty(r, old)
                PICK -> pick(old)
                else -> item(r, old)
            }
        }

        private fun header(r: Row, old: View?): View {
            val t = (old as? TextView) ?: TextView(act).apply {
                textSize = 11f
                setTextColor(C.DIM)
                typeface = Typeface.DEFAULT_BOLD
                letterSpacing = 0.08f
                setPadding(dp(6), dp(14), dp(6), dp(6))
            }
            t.text = r.title.uppercase()
            return t
        }

        private fun empty(r: Row, old: View?): View {
            val box = (old as? LinearLayout) ?: LinearLayout(act).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(dp(8), dp(22), dp(8), dp(22))
                addView(TextView(act).apply { textSize = 14f; setTextColor(C.DIM); gravity = Gravity.CENTER })
                addView(TextView(act).apply { textSize = 13f; setTextColor(C.DIM); gravity = Gravity.CENTER; setPadding(0, dp(8), 0, 0) })
            }
            (box.getChildAt(0) as TextView).text = r.title
            val s = box.getChildAt(1) as TextView
            s.text = r.sub
            s.visibility = if (r.sub.isEmpty()) View.GONE else View.VISIBLE
            return box
        }

        private fun pick(old: View?): View {
            if (old != null) return old
            val row = LinearLayout(act).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
                background = ripple(act, C.FIELD, 10, C.EDGE)
                setOnClickListener { onPickFolder() }
                layoutParams = AbsListView_lp(dp(52))
            }
            row.addView(IconButton(act, Ic.FOLDERPLUS, Color.TRANSPARENT).apply { isClickable = false; background = null }, LinearLayout.LayoutParams(dp(36), dp(36)).apply { marginEnd = dp(8) })
            row.addView(TextView(act).apply { text = "Add folder from files"; textSize = 15f; setTextColor(C.TEXT) })
            val w = FrameWrap(row)
            return w
        }

        private fun item(r: Row, old: View?): View {
            val holder = (old as? FrameWrap) ?: FrameWrap(buildItem())
            val row = holder.row
            val icon = row.getChildAt(0) as IconButton
            val name = row.getChildAt(1) as LinearLayout
            val title = name.getChildAt(0) as TextView
            val sub = name.getChildAt(1) as TextView
            val act1 = row.getChildAt(2) as IconButton
            title.text = r.title
            val isOn = r.key.isNotEmpty() && r.key == playing
            row.background = ripple(act, if (isOn) C.ROWSEL else C.PANEL, 10)
            when (r.type) {
                DRUM -> { icon.set(Ic.NOTE); sub.visibility = View.GONE }
                FILE -> { icon.set(Ic.NOTE); sub.visibility = View.GONE }
                FOLDER, DIR -> { icon.set(Ic.FOLDER); sub.visibility = View.GONE }
            }
            if (r.type == DRUM || r.type == FILE) {
                act1.visibility = View.VISIBLE
                act1.set(if (added.contains(r.key) || (r.type == FILE && addedKey(r.key))) Ic.CHECK else Ic.PLUS)
                act1.setOnClickListener { addRow(r) }
                row.setOnClickListener { preview(r.key, r.kind) }
                row.setOnLongClickListener { false }
            } else {
                act1.visibility = View.GONE
                row.setOnClickListener {
                    if (r.type == FOLDER) openFolder(r.folder!!) else {
                        trail.add(r.entry!!.name to r.entry.docId)
                        loadDir()
                    }
                }
                row.setOnLongClickListener {
                    if (r.type == FOLDER) { folderMenu(r.folder!!); true } else false
                }
            }
            return holder
        }

        private fun buildItem(): LinearLayout {
            val row = LinearLayout(act).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(6), 0, dp(8), 0)
            }
            row.addView(IconButton(act, Ic.NOTE, Color.TRANSPARENT, C.DIM).apply { isClickable = false; background = null }, LinearLayout.LayoutParams(dp(32), dp(32)).apply { marginEnd = dp(6) })
            val name = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
            name.addView(TextView(act).apply {
                textSize = 15f
                setTextColor(C.TEXT)
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
            })
            name.addView(TextView(act).apply { textSize = 12f; setTextColor(C.DIM); visibility = View.GONE })
            row.addView(name, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            row.addView(IconButton(act, Ic.PLUS, C.BTN, C.TEXT), LinearLayout.LayoutParams(dp(36), dp(36)))
            return row
        }
    }

    private fun AbsListView_lp(h: Int) = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, h)

    /** Gives every list row a fixed height and a small gap under it. */
    private inner class FrameWrap(val row: LinearLayout) : LinearLayout(act) {
        init {
            orientation = VERTICAL
            setPadding(0, dp(3), 0, dp(3))
            addView(row, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(52)))
        }
    }
}
