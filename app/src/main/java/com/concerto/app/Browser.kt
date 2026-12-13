package com.concerto.app

import android.app.Activity
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.net.Uri
import android.provider.DocumentsContract
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.AbsListView
import android.widget.BaseAdapter
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.PopupWindow
import android.widget.TextView

class BrowserNode(
    val tree: Uri, val docId: String, val name: String,
    val folder: Boolean, val depth: Int, val root: Boolean
) {
    var expanded = false
    var loading = false
}

internal class Child(val id: String, val name: String, val folder: Boolean)


/**
 * Waveform of the file being previewed, drawn like a clip on the timeline (lighter block, dark
 * min/max bars, stereo split into two halves). The bars come from the file's own decoded audio,
 * and a playhead follows the preview.
 */
internal class PreviewWave(act: Activity) : View(act) {
    private val d = resources.displayMetrics.density
    private val box = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = C.ACC }
    private val bar = Paint().apply { color = 0xCC0A0E1C.toInt() }
    private val shade = Paint().apply { color = 0x33FFFFFF }
    private val head = Paint().apply { color = 0xFFFFFFFF.toInt(); strokeWidth = 2f * d }
    private val hint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xCC0A0E1C.toInt(); textSize = 12f * d; textAlign = Paint.Align.CENTER }
    private val rect = RectF()

    /** Min/max pairs per column for the left (and right) channel. */
    var peaksL: FloatArray? = null
    var peaksR: FloatArray? = null
    var failed = false
    /** 0..1 while previewing, below 0 when stopped. */
    var progress = -1f
        set(v) { field = v; invalidate() }

    fun setData(l: FloatArray?, r: FloatArray?) {
        peaksL = l; peaksR = r; failed = l == null; invalidate()
    }

    private fun lane(c: Canvas, pk: FloatArray, top: Float, bottom: Float) {
        val cols = pk.size / 2
        val w = rect.width()
        val mid = (top + bottom) / 2f
        val amp = (bottom - top) / 2f - 3f * d
        val step = w / cols
        bar.strokeWidth = maxOf(1f, step)
        for (i in 0 until cols) {
            val x = rect.left + (i + 0.5f) * step
            val y1 = mid - pk[i * 2 + 1] * amp
            val y2 = maxOf(mid - pk[i * 2] * amp, y1 + 1f)
            c.drawLine(x, y1, x, y2, bar)
        }
    }

    override fun onDraw(c: Canvas) {
        rect.set(0f, 0f, width.toFloat(), height.toFloat())
        c.drawRoundRect(rect, 6f * d, 6f * d, box)
        c.save()
        c.clipRect(rect)
        val l = peaksL
        val r = peaksR
        if (l != null) {
            if (r != null) {
                val mid = rect.centerY()
                lane(c, l, rect.top, mid)
                lane(c, r, mid, rect.bottom)
                bar.color = 0x330A0E1C
                c.drawRect(rect.left, mid, rect.right, mid + 1f, bar)
                bar.color = 0xCC0A0E1C.toInt()
            } else lane(c, l, rect.top, rect.bottom)
        } else {
            c.drawText(if (failed) "No preview available" else "Reading audio…", rect.centerX(), rect.centerY() + 4f * d, hint)
        }
        if (progress >= 0f && l != null) {
            val x = rect.left + rect.width() * progress.coerceIn(0f, 1f)
            c.drawRect(rect.left, rect.top, x, rect.bottom, shade)
            c.drawLine(x, rect.top, x, rect.bottom, head)
        }
        c.restore()
    }
}

/** Carried as the local state while an audio file is dragged from the browser to the timeline. */
class BrowserDrag(val uri: Uri, val name: String)

/**
 * File browser for the left side of the editor. Folders are added with the system folder picker,
 * remembered between launches, and expanded in place. Tapping an audio file opens a small menu beside it with its waveform and Add, Preview and Stop icon buttons.
 */
class BrowserPanel(private val act: Activity) : LinearLayout(act) {
    var onAddFolder: (() -> Unit)? = null
    var onOpenFile: ((Uri, String) -> Unit)? = null
    var onMessage: ((String) -> Unit)? = null

    private val dens = resources.displayMetrics.density
    private fun dp(v: Int) = (v * dens).toInt()

    private val nodes = ArrayList<BrowserNode>()
    private val prefs = act.getSharedPreferences("browser", Context.MODE_PRIVATE)
    private val list = ListView(act)
    private val empty = TextView(act)
    private val edge = View(act)

    /** In the phone's bottom sheet the divider runs along the top and is drawn by the sheet, so the right edge line goes. */
    fun sheet(on: Boolean) {
        docked = on
        edge.visibility = if (on) View.GONE else View.VISIBLE
    }

    private val adapter = object : BaseAdapter() {
        override fun getCount(): Int = nodes.size
        override fun getItem(position: Int): Any = nodes[position]
        override fun getItemId(position: Int): Long = position.toLong()
        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val row = (convertView as? LinearLayout) ?: makeRow()
            bind(row, nodes[position])
            return row
        }
    }

    init {
        orientation = LinearLayout.HORIZONTAL
        val col = LinearLayout(act)
        col.orientation = LinearLayout.VERTICAL
        col.setBackgroundColor(C.PANEL)

        val head = TextView(act)
        head.text = "Browser"
        head.textSize = 14f
        head.setTextColor(C.TEXT)
        head.typeface = Typeface.DEFAULT_BOLD
        head.gravity = Gravity.CENTER_VERTICAL
        head.setPadding(dp(12), 0, dp(12), 0)
        col.addView(head, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(39)))
        val rule = View(act)
        rule.setBackgroundColor(C.LINE)
        col.addView(rule, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)))

        val addBtn = LinearLayout(act)
        addBtn.orientation = LinearLayout.HORIZONTAL
        addBtn.gravity = Gravity.CENTER
        val box = GradientDrawable()
        box.cornerRadius = dp(6).toFloat()
        box.setColor(C.BG)
        box.setStroke(dp(1), C.LINE)
        addBtn.background = box
        addBtn.contentDescription = "Add folder from files"
        addBtn.setOnClickListener { onAddFolder?.invoke() }
        addBtn.pressAnim()
        val plusIcon = ImageView(act)
        plusIcon.setImageResource(R.drawable.ic_folder_plus)
        plusIcon.setColorFilter(C.TEXT)
        addBtn.addView(plusIcon, LinearLayout.LayoutParams(dp(16), dp(16)))
        val addText = TextView(act)
        addText.text = "Add folder from files"
        addText.textSize = 13f
        addText.setTextColor(C.TEXT)
        val addTextLp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        addTextLp.marginStart = dp(8)
        addBtn.addView(addText, addTextLp)
        val addLp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(34))
        addLp.setMargins(dp(10), dp(10), dp(10), dp(8))
        col.addView(addBtn, addLp)

        list.divider = null
        list.dividerHeight = 0
        list.selector = ColorDrawable(0)
        list.overScrollMode = View.OVER_SCROLL_NEVER
        list.adapter = adapter
        list.setOnItemClickListener { _, v, pos, _ -> onClickNode(v, pos) }
        list.setOnItemLongClickListener { _, v, pos, _ -> startFileDrag(v, pos) }

        empty.text = "No folders yet.\nAdd a folder to browse and import audio."
        empty.textSize = 13f
        empty.setTextColor(C.DIM)
        empty.gravity = Gravity.CENTER
        empty.setPadding(dp(16), 0, dp(16), 0)

        val frame = FrameLayout(act)
        frame.addView(list, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        val emptyLp = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP)
        emptyLp.topMargin = dp(24)
        frame.addView(empty, emptyLp)
        col.addView(frame, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
        edge.setBackgroundColor(C.LINE)
        addView(edge, LinearLayout.LayoutParams(dp(1), ViewGroup.LayoutParams.MATCH_PARENT))

        restore()
        refresh()
    }

    // ---- rows ----
    private fun makeRow(): LinearLayout {
        val row = LinearLayout(act)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        row.layoutParams = AbsListView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(34))
        val press = StateListDrawable()
        press.addState(intArrayOf(android.R.attr.state_pressed), ColorDrawable(C.LINE))
        press.addState(intArrayOf(), ColorDrawable(0))
        row.background = press

        row.addView(ImageView(act), LinearLayout.LayoutParams(dp(16), dp(16)))
        val kindLp = LinearLayout.LayoutParams(dp(16), dp(16))
        kindLp.marginStart = dp(4)
        row.addView(ImageView(act), kindLp)
        val name = TextView(act)
        name.textSize = 13f
        name.setTextColor(C.TEXT)
        name.setSingleLine()
        name.ellipsize = android.text.TextUtils.TruncateAt.END
        val nameLp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        nameLp.marginStart = dp(8)
        row.addView(name, nameLp)
        val x = ImageView(act)
        x.setPadding(dp(6), dp(6), dp(6), dp(6))
        x.contentDescription = "Remove folder"
        x.pressAnim()
        row.addView(x, LinearLayout.LayoutParams(dp(28), dp(28)))
        return row
    }

    private fun bind(row: LinearLayout, n: BrowserNode) {
        row.setPadding(dp(8 + n.depth * 14), 0, dp(6), 0)
        val chev = row.getChildAt(0) as ImageView
        val kind = row.getChildAt(1) as ImageView
        val name = row.getChildAt(2) as TextView
        val x = row.getChildAt(3) as ImageView
        if (n.folder) {
            chev.visibility = View.VISIBLE
            chev.setImageResource(if (n.expanded) R.drawable.ic_chev_d else R.drawable.ic_chev_r)
            chev.setColorFilter(C.DIM)
            kind.setImageResource(R.drawable.ic_folder)
            kind.setColorFilter(C.TEXT)
        } else {
            chev.visibility = View.INVISIBLE
            kind.setImageResource(R.drawable.ic_music)
            kind.setColorFilter(C.ACC)
        }
        name.text = if (n.loading) n.name + "  …" else n.name
        if (n.root) {
            x.visibility = View.VISIBLE
            x.setImageResource(R.drawable.ic_x)
            x.setColorFilter(C.DIM)
            x.setOnClickListener { removeRoot(n) }
        } else {
            x.visibility = View.GONE
            x.setOnClickListener(null)
        }
    }

    private fun refresh() {
        adapter.notifyDataSetChanged()
        empty.visibility = if (nodes.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun onClickNode(row: View, pos: Int) {
        val n = nodes.getOrNull(pos) ?: return
        if (n.folder) toggle(n)
        else showFileMenu(row, n)
    }

    // ---- file menu with preview ----
    private var filePop: PopupWindow? = null
    /** True in the phone's bottom sheet: the preview card then opens over the empty timeline just above the sheet. */
    private var docked = false
    private var player: MediaPlayer? = null

    private fun stopPreview() {
        player?.let {
            try { it.stop() } catch (e: Exception) { }
            it.release()
        }
        player = null
    }

    private fun startPreview(uri: Uri) {
        stopPreview()
        try {
            val mp = MediaPlayer()
            player = mp
            mp.setAudioAttributes(
                AudioAttributes.Builder()
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .build()
            )
            mp.setDataSource(act, uri)
            mp.setOnPreparedListener { if (player === it) it.start() }
            mp.setOnCompletionListener { if (player === it) stopPreview() }
            mp.setOnErrorListener { _, _, _ ->
                stopPreview()
                onMessage?.invoke("Couldn’t preview that file.")
                true
            }
            mp.prepareAsync()
        } catch (e: Exception) {
            stopPreview()
            onMessage?.invoke("Couldn’t preview that file.")
        }
    }

    /** Min and max per column, so the popup can draw the file's real waveform. */
    private fun columns(pcm: FloatArray, cols: Int): FloatArray {
        val out = FloatArray(cols * 2)
        if (pcm.isEmpty()) return out
        for (i in 0 until cols) {
            val s = (i.toLong() * pcm.size / cols).toInt()
            val e = maxOf(s + 1, ((i + 1).toLong() * pcm.size / cols).toInt()).coerceAtMost(pcm.size)
            var mn = 0f
            var mx = 0f
            for (k in s until e) {
                val v = pcm[k]
                if (v < mn) mn = v
                if (v > mx) mx = v
            }
            out[i * 2] = mn
            out[i * 2 + 1] = mx
        }
        return out
    }

    private val ticker = Handler(Looper.getMainLooper())

    /** A small menu beside the tapped file: its waveform, then Add, Preview and Stop as icon buttons. */
    private fun showFileMenu(row: View, n: BrowserNode) {
        filePop?.dismiss()
        stopPreview()
        val uri = DocumentsContract.buildDocumentUriUsingTree(n.tree, n.docId)
        val menuW = dp(240)

        fun iconBtn(res: Int, fill: Int, label: String, onClick: () -> Unit) = ImageView(act).apply {
            setImageResource(res)
            setColorFilter(C.onFill(fill))
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            setPadding(dp(9), dp(9), dp(9), dp(9))
            contentDescription = label
            background = GradientDrawable().apply {
                setColor(fill)
                cornerRadius = dp(8).toFloat()
            }
            pressAnim()
            setOnClickListener { onClick() }
        }

        val col = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), dp(10), dp(10), dp(10))
        }
        val inner = if (docked) (act.window.decorView.width - dp(32)).coerceAtLeast(dp(240)) else menuW
        val nameView = TextView(act).apply {
            text = n.name
            textSize = 12f
            setTextColor(C.DIM)
            setSingleLine()
            ellipsize = android.text.TextUtils.TruncateAt.MIDDLE
        }

        val wave = PreviewWave(act)

        val btns = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL }
        val gap = dp(8)
        val pop = if (docked) PopupWindow(col, inner, ViewGroup.LayoutParams.WRAP_CONTENT)
        else PopupWindow(col, ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        pop.animationStyle = R.style.PopAnim
        btns.addView(iconBtn(R.drawable.ic_plus, C.ACC, "Add to timeline") {
            // Short pause so the button's spring-back is visible before the menu closes.
            col.postDelayed({
                pop.dismiss()
                onOpenFile?.invoke(uri, n.name)
            }, 140)
        }, LinearLayout.LayoutParams(0, dp(40), 1f))
        btns.addView(iconBtn(R.drawable.ic_play, C.m(0xFF3B4352.toInt()), "Preview") { startPreview(uri) },
            LinearLayout.LayoutParams(0, dp(40), 1f).apply { marginStart = gap })
        btns.addView(iconBtn(R.drawable.ic_stop, C.m(0xFF3B4352.toInt()), "Stop") { stopPreview() },
            LinearLayout.LayoutParams(0, dp(40), 1f).apply { marginStart = gap })
        if (docked) {
            // Name and a close button on top, then the waveform with the three buttons beside it.
            val head = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            head.addView(nameView, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            head.addView(ImageView(act).apply {
                setImageResource(R.drawable.ic_x)
                setColorFilter(C.DIM)
                scaleType = ImageView.ScaleType.CENTER_INSIDE
                setPadding(dp(4), dp(4), dp(4), dp(4))
                contentDescription = "Close preview"
                setOnClickListener { pop.dismiss() }
            }, LinearLayout.LayoutParams(dp(24), dp(24)))
            col.addView(head, LinearLayout.LayoutParams(inner - dp(20), ViewGroup.LayoutParams.WRAP_CONTENT))
            val body = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            body.addView(wave, LinearLayout.LayoutParams(0, dp(48), 1f).apply { marginEnd = dp(10) })
            body.addView(btns, LinearLayout.LayoutParams(dp(156), dp(40)))
            col.addView(body, LinearLayout.LayoutParams(inner - dp(20), ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6) })
        } else {
            col.addView(nameView, LinearLayout.LayoutParams(menuW - dp(20), ViewGroup.LayoutParams.WRAP_CONTENT))
            col.addView(wave, LinearLayout.LayoutParams(menuW - dp(20), dp(64)).apply { topMargin = dp(8) })
            col.addView(btns, LinearLayout.LayoutParams(menuW - dp(20), ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(10) })
        }

        pop.setBackgroundDrawable(GradientDrawable().apply {
            setColor(C.PANEL)
            setStroke(dp(1), C.LINE)
            cornerRadius = dp(10).toFloat()
        })
        pop.elevation = dp(8).toFloat()
        // Docked on the phone the card stays put so another file can be tapped; it has its own close button.
        pop.isOutsideTouchable = !docked
        pop.isFocusable = !docked

        // Playhead follows the preview player.
        val tick = object : Runnable {
            override fun run() {
                val mp = player
                try {
                    wave.progress = if (mp != null && mp.isPlaying && mp.duration > 0)
                        mp.currentPosition.toFloat() / mp.duration else -1f
                } catch (e: Exception) { wave.progress = -1f }
                if (filePop === pop) ticker.postDelayed(this, 33)
            }
        }
        pop.setOnDismissListener {
            stopPreview()
            ticker.removeCallbacks(tick)
            if (filePop === pop) filePop = null
        }
        filePop = pop

        // Decode the file in the background and draw its own waveform once ready.
        Thread {
            var l: FloatArray? = null
            var r: FloatArray? = null
            try {
                val d = AudioDecoder.decode(act, uri, SR)
                l = columns(d.left, 320)
                r = d.right?.let { columns(it, 320) }
            } catch (e: Throwable) { }
            act.runOnUiThread { if (filePop === pop) wave.setData(l, r) }
        }.start()

        // Opens beside the tapped file, level with its row.
        if (docked) {
            // Sits on the timeline, just above the top edge of the browser sheet and across the full width.
            val loc = IntArray(2)
            getLocationInWindow(loc)
            val rootH = act.window.decorView.height
            pop.showAtLocation(this, Gravity.BOTTOM or Gravity.START, dp(16), rootH - loc[1] + dp(8))
        } else {
            pop.showAsDropDown(row, row.width - dp(24), -row.height - dp(4))
        }
        ticker.post(tick)
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        filePop?.dismiss()
        stopPreview()
    }

    /** Long press on an audio file starts a drag that the timeline accepts as a drop. */
    private fun startFileDrag(row: View, pos: Int): Boolean {
        val n = nodes.getOrNull(pos) ?: return false
        if (n.folder) return false
        val uri = DocumentsContract.buildDocumentUriUsingTree(n.tree, n.docId)
        val clip = ClipData.newPlainText(n.name, n.name)
        return row.startDragAndDrop(clip, View.DragShadowBuilder(row), BrowserDrag(uri, n.name), 0)
    }

    // ---- folders ----
    fun addTree(uri: Uri) {
        if (nodes.any { it.root && it.tree == uri }) {
            onMessage?.invoke("That folder is already added.")
            return
        }
        Thread {
            val made = try { rootNode(uri) } catch (e: Exception) { null }
            act.runOnUiThread {
                if (made == null) {
                    onMessage?.invoke("Couldn’t open that folder.")
                } else {
                    nodes.add(made)
                    persist()
                    refresh()
                }
            }
        }.start()
    }

    private fun restore() {
        val saved = prefs.getString("trees", "") ?: ""
        val granted = act.contentResolver.persistedUriPermissions
        val uris = saved.split("\n").filter { it.isNotBlank() }.map { Uri.parse(it) }
            .filter { u -> granted.any { it.uri == u && it.isReadPermission } }
        if (uris.isEmpty()) return
        Thread {
            val made = ArrayList<BrowserNode>()
            for (u in uris) {
                try { made.add(rootNode(u)) } catch (e: Exception) { }
            }
            act.runOnUiThread {
                nodes.addAll(made)
                refresh()
            }
        }.start()
    }

    private fun persist() {
        val text = nodes.filter { it.root }.joinToString("\n") { it.tree.toString() }
        prefs.edit().putString("trees", text).apply()
    }

    private fun rootNode(tree: Uri): BrowserNode {
        val docId = DocumentsContract.getTreeDocumentId(tree)
        val name = displayName(DocumentsContract.buildDocumentUriUsingTree(tree, docId)) ?: "Folder"
        return BrowserNode(tree, docId, name, true, 0, true)
    }

    private fun displayName(doc: Uri): String? =
        act.contentResolver.query(doc, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }

    private fun isAudio(name: String, mime: String?): Boolean {
        if (mime != null && (mime.startsWith("audio/") || mime == "application/ogg")) return true
        return name.substringAfterLast('.', "").lowercase() in AUDIO_EXT
    }

    private fun children(tree: Uri, docId: String): List<Child> {
        val uri = DocumentsContract.buildChildDocumentsUriUsingTree(tree, docId)
        val cols = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE
        )
        val out = ArrayList<Child>()
        act.contentResolver.query(uri, cols, null, null, null)?.use { c ->
            while (c.moveToNext()) {
                val id = c.getString(0) ?: continue
                val name = c.getString(1) ?: continue
                val mime = c.getString(2)
                val dir = mime == DocumentsContract.Document.MIME_TYPE_DIR
                if (dir || isAudio(name, mime)) out.add(Child(id, name, dir))
            }
        }
        out.sortWith(compareBy<Child>({ !it.folder }, { it.name.lowercase() }))
        return out
    }

    private fun toggle(n: BrowserNode) {
        if (n.loading) return
        val at = nodes.indexOf(n)
        if (at < 0) return
        if (n.expanded) {
            var end = at + 1
            while (end < nodes.size && nodes[end].depth > n.depth) end++
            nodes.subList(at + 1, end).clear()
            n.expanded = false
            refresh()
            return
        }
        n.loading = true
        refresh()
        Thread {
            val kids = try { children(n.tree, n.docId) } catch (e: Exception) { null }
            act.runOnUiThread {
                n.loading = false
                val pos = nodes.indexOf(n)
                if (pos >= 0) {
                    if (kids == null) {
                        onMessage?.invoke("Couldn’t read that folder.")
                    } else {
                        n.expanded = true
                        nodes.addAll(pos + 1, kids.map { BrowserNode(n.tree, it.id, it.name, it.folder, n.depth + 1, false) })
                        if (kids.isEmpty()) onMessage?.invoke("No audio files in that folder.")
                    }
                }
                refresh()
            }
        }.start()
    }

    private fun removeRoot(n: BrowserNode) {
        val at = nodes.indexOf(n)
        if (at < 0) return
        var end = at + 1
        while (end < nodes.size && nodes[end].depth > n.depth) end++
        nodes.subList(at, end).clear()
        try {
            act.contentResolver.releasePersistableUriPermission(n.tree, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (e: Exception) {
        }
        persist()
        refresh()
    }

    companion object {
        private val AUDIO_EXT = setOf("mp3", "wav", "m4a", "ogg", "flac", "aac", "opus", "amr", "3gp")
    }
}
