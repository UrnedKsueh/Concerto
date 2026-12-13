package com.concerto.app.stepseq

import android.app.Activity
import com.concerto.app.PluginHost
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.ContentValues
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

open class MainActivity : Activity() {
    protected open val floating: Boolean get() = false

    private lateinit var rack: RackView
    private lateinit var playBtn: IconButton
    private lateinit var snapBtn: TextView
    private lateinit var bpmBtn: TextView
    private val player = Player()
    private var pattern = Pattern()
    private var loop = true
    private var playToken = 0
    private var sel = 0
    private var browser: Browser? = null
    private val undo = ArrayList<String>()
    private val redo = ArrayList<String>()
    private val snaps = listOf("1/4" to 4.0, "1/8" to 2.0, "1/16" to 1.0, "1/32" to 0.5)
    private var snapIdx = 2
    private var playBars = 0
    private var playBpm = 0
    private var playLoop = true
    private var liveBusy = false
    private var liveDirty = false

    private val asPlugin: Boolean get() = intent?.action == "com.concerto.action.PLUGIN"

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        SampleLib.init(this)
        val prefs = getSharedPreferences("ss", MODE_PRIVATE)
        val saved = prefs.getString("pattern", null)
        if (saved != null) try { pattern = Store.fromJson(saved) } catch (e: Exception) { }
        snapIdx = prefs.getInt("snap", 2).coerceIn(0, snaps.size - 1)
        loop = prefs.getBoolean("loop", true)
        sel = prefs.getInt("sel", 0).coerceIn(0, pattern.channels.size - 1)
        val hostBpm = intent?.getDoubleExtra("com.concerto.extra.BPM", 0.0) ?: 0.0
        if (asPlugin && hostBpm >= 30.0 && pattern.channels.all { it.notes.isEmpty() }) pattern.bpm = Math.round(hostBpm).toInt().coerceIn(30, 300)
        val used = pattern.channels.mapNotNull { it.uri }
        if (used.isNotEmpty()) Thread { for (u in used) SampleLib.get(u) }.start()

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply { setColor(C.RACKBG); cornerRadius = dp(14).toFloat(); setStroke(dp(1), C.EDGE) }
            clipToOutline = true
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(10), dp(10), dp(6))
        }
        val tools = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val sz = dp(38)
        playBtn = IconButton(this, Ic.PLAY).apply { setOnClickListener { togglePlay() } }
        snapBtn = chip(this, "", C.BTN) { snapMenu(it) }
        bpmBtn = chip(this, "", C.BTN) { tempoDialog() }
        val undoBtn = IconButton(this, Ic.UNDO).apply { setOnClickListener { undoStep() } }
        val menuBtn = IconButton(this, Ic.MORE).apply { setOnClickListener { mainMenu(it) } }
        val barBtn = IconButton(this, Ic.ADDBAR, C.ACC).apply {
            setOnClickListener { addBar() }
            setOnLongClickListener { removeBar(); true }
        }
        tools.addView(playBtn, LinearLayout.LayoutParams(sz, sz).apply { marginEnd = dp(6) })
        tools.addView(undoBtn, LinearLayout.LayoutParams(sz, sz).apply { marginEnd = dp(6) })
        tools.addView(snapBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, sz).apply { marginEnd = dp(6) })
        tools.addView(bpmBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, sz).apply { marginEnd = dp(6) })
        tools.addView(menuBtn, LinearLayout.LayoutParams(sz, sz).apply { marginEnd = dp(6) })
        tools.addView(barBtn, LinearLayout.LayoutParams(sz, sz))
        val scroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(tools)
        }
        header.addView(scroll, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        if (asPlugin) {
            val send = chip(this, "Send", C.ACC, 0xFF1A1208.toInt()) { export(3) }
            header.addView(send, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, sz).apply { marginStart = dp(8); marginEnd = dp(6) })
            header.addView(IconButton(this, Ic.CLOSE).apply { setOnClickListener { setResult(RESULT_CANCELED); finish() } }, LinearLayout.LayoutParams(sz, sz))
        }
        card.addView(header)

        rack = RackView(this)
        rack.pattern = pattern
        rack.sel = sel
        rack.snap = snaps[snapIdx].second
        rack.onBeforeEdit = { snapshot() }
        rack.onEdited = { save(); liveUpdate() }
        rack.onSelect = { selectChannel(it) }
        rack.onAdd = { addMenu() }
        rack.onChannelMenu = { channelMenu(it) }
        rack.onPreview = { previewChannel(it) }
        card.addView(rack, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        if (floating) {
            setContentView(card)
            setFinishOnTouchOutside(false)
            sizeFloating()
        } else {
            val root = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundColor(C.BG)
                fitsSystemWindows = true
                setPadding(dp(8), dp(8), dp(8), dp(8))
            }
            root.addView(card, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            setContentView(root)
        }
        refreshLabels()
    }

    private fun sizeFloating() {
        window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        window.setGravity(Gravity.CENTER)
        window.setDimAmount(0.55f)
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        if (floating) sizeFloating()
    }

    override fun onPause() {
        super.onPause()
        stopPlay()
        save()
    }

    private fun refreshLabels() {
        snapBtn.text = snaps[snapIdx].first + " \u25BE"
        bpmBtn.text = pattern.bpm.toString() + " BPM"
    }

    private fun save() {
        getSharedPreferences("ss", MODE_PRIVATE).edit()
            .putString("pattern", Store.toJson(pattern)).putInt("snap", snapIdx)
            .putBoolean("loop", loop).putInt("sel", sel).apply()
    }

    private fun popup(anchor: View, items: List<String>, pick: (Int) -> Unit) {
        var pw: PopupWindow? = null
        val rowH = dp(40)
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(4), dp(4), dp(4), dp(4))
        }
        items.forEachIndexed { i, label ->
            col.addView(TextView(this).apply {
                text = label
                textSize = 14f
                setTextColor(C.TEXT)
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(16), 0, dp(20), 0)
                background = ripple(this@MainActivity, Color.TRANSPARENT, 8)
                setOnClickListener { pw?.dismiss(); pick(i) }
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, rowH))
        }
        val sv = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            addView(col)
        }
        val loc = IntArray(2)
        anchor.getLocationOnScreen(loc)
        val below = resources.displayMetrics.heightPixels - (loc[1] + anchor.height) - dp(16)
        val want = items.size * rowH + dp(8)
        val h = minOf(want, maxOf(below, dp(120)))
        val w = PopupWindow(sv, dp(200), h, true)
        pw = w
        w.setBackgroundDrawable(GradientDrawable().apply {
            setColor(C.PANEL)
            cornerRadius = dp(10).toFloat()
            setStroke(dp(1), C.EDGE)
        })
        w.elevation = dp(8).toFloat()
        w.showAsDropDown(anchor, 0, dp(4))
    }

    private fun snapMenu(anchor: View) {
        popup(anchor, snaps.mapIndexed { i, s -> (if (i == snapIdx) "\u2713 " else "") + s.first }) { i ->
            snapIdx = i
            rack.snap = snaps[snapIdx].second
            refreshLabels()
            save()
        }
    }

    private fun mainMenu(anchor: View) {
        val acts = ArrayList<Pair<String, () -> Unit>>()
        acts.add(((if (loop) "\u2713 " else "") + "Loop") to { loop = !loop; save(); liveUpdate() })
        acts.add(("Tempo: " + pattern.bpm) to { tempoDialog() })
        acts.add(("Length: " + pattern.bars + (if (pattern.bars == 1) " bar" else " bars")) to {
            numberDialog("Length in bars", pattern.bars, 1, MAX_BARS) { setBars(it) }
        })
        acts.add("Remove last bar" to { removeBar() })
        acts.add("Redo" to { redoStep() })
        acts.add("Clear all" to { clearAll() })
        acts.add("Save WAV" to { export(0) })
        acts.add("Share WAV" to { export(1) })
        popup(anchor, acts.map { it.first }) { i -> acts[i].second() }
    }

    private fun tempoDialog() {
        numberDialog("Tempo (BPM)", pattern.bpm, 30, 300) {
            snapshot()
            pattern.bpm = it
            refreshLabels()
            save()
            liveUpdate()
        }
    }

    private fun setBars(n: Int) {
        snapshot()
        pattern.bars = n.coerceIn(1, MAX_BARS)
        pattern.fit()
        rack.relayout()
        save()
        liveUpdate()
    }

    private fun addBar() {
        if (pattern.bars >= MAX_BARS) { toast("Up to " + MAX_BARS + " bars."); return }
        setBars(pattern.bars + 1)
        rack.scrollToBar(pattern.bars - 1)
    }

    private fun removeBar() {
        if (pattern.bars <= 1) { toast("Keep at least one bar."); return }
        val lastStart = (pattern.bars - 1) * STEPS_PER_BAR
        val hasNotes = pattern.channels.any { ch -> ch.notes.any { it.step >= lastStart } }
        if (!hasNotes) { setBars(pattern.bars - 1); return }
        AlertDialog.Builder(this).setTitle("Remove last bar and its notes?")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Remove") { _, _ -> setBars(pattern.bars - 1) }
            .show()
    }

    private fun numberDialog(title: String, cur: Int, min: Int, max: Int, set: (Int) -> Unit) {
        val et = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            setText(cur.toString())
            setSelection(text.length)
        }
        AlertDialog.Builder(this).setTitle(title + " (" + min + " to " + max + ")").setView(et)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("OK") { _, _ ->
                val v = et.text.toString().toIntOrNull()
                if (v == null) toast("Enter a number.") else set(v.coerceIn(min, max))
            }.show()
    }

    private fun selectChannel(i: Int) {
        sel = i.coerceIn(0, pattern.channels.size - 1)
        rack.sel = sel
        rack.invalidate()
        save()
    }

    private fun previewChannel(i: Int) {
        val ch = pattern.channels.getOrNull(i)?.copy() ?: return
        Thread {
            val r = Synth.preview(ch, ROOT)
            if (r.l.isNotEmpty()) Player.oneShot(r)
        }.start()
    }

    private fun uniqueName(base: String): String {
        if (pattern.channels.none { it.name == base }) return base
        var k = 2
        while (pattern.channels.any { it.name == base + " " + k }) k++
        return base + " " + k
    }

    private fun addChannel(ch: Channel) {
        snapshot()
        pattern.channels.add(ch)
        rack.relayout()
        selectChannel(pattern.channels.size - 1)
        val idx = pattern.channels.size - 1
        rack.post { rack.scrollToRow(idx) }
        save()
        liveUpdate()
    }

    private fun addMenu() {
        browser = Browser(
            this,
            { which ->
                val vol = if (which == HAT) 0.6f else 0.8f
                addChannel(Channel(uniqueName(KIND_NAMES[which]), which, vol))
            },
            { uri, name -> addChannel(Channel(uniqueName(name), SAMPLE, 0.8f, 0f, false, ArrayList(), uri)) },
            { pickFolder() },
            { uri -> pattern.channels.any { it.uri == uri } }
        ).also { it.show() }
    }

    private fun pickFolder() {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
            addFlags(
                Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or
                    Intent.FLAG_GRANT_PREFIX_URI_PERMISSION
            )
        }
        try {
            startActivityForResult(i, REQ_FOLDER)
        } catch (e: ActivityNotFoundException) {
            toast("No file picker found on this device.")
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_FOLDER && resultCode == RESULT_OK) {
            val u = data?.data ?: return
            Folders.add(this, u)
            val b = browser
            if (b != null && b.isShowing()) b.refreshFolders() else addMenu()
        }
    }

    private fun channelMenu(i: Int) {
        val ch = pattern.channels.getOrNull(i) ?: return
        AlertDialog.Builder(this).setTitle(ch.name)
            .setItems(arrayOf("Rename", "Clear notes", "Delete channel")) { _, which ->
                when (which) {
                    0 -> renameDialog(i)
                    1 -> {
                        snapshot()
                        ch.notes.clear()
                        rack.invalidate()
                        save()
                        liveUpdate()
                    }
                    2 -> {
                        if (pattern.channels.size <= 1) { toast("Keep at least one channel."); return@setItems }
                        snapshot()
                        pattern.channels.removeAt(i)
                        rack.relayout()
                        selectChannel(sel.coerceIn(0, pattern.channels.size - 1))
                        save()
                        liveUpdate()
                    }
                }
            }.show()
    }

    private fun renameDialog(i: Int) {
        val ch = pattern.channels.getOrNull(i) ?: return
        val et = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_TEXT
            setText(ch.name)
            setSelection(text.length)
        }
        AlertDialog.Builder(this).setTitle("Rename channel").setView(et)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("OK") { _, _ ->
                val s = et.text.toString().trim()
                if (s.isNotEmpty()) {
                    snapshot()
                    ch.name = s
                    rack.invalidate()
                    save()
                }
            }.show()
    }

    private fun snapshot() {
        undo.add(Store.toJson(pattern))
        if (undo.size > 60) undo.removeAt(0)
        redo.clear()
    }

    private fun restore(json: String) {
        pattern = Store.fromJson(json)
        rack.pattern = pattern
        selectChannel(sel.coerceIn(0, pattern.channels.size - 1))
        refreshLabels()
        save()
        liveUpdate()
    }

    private fun undoStep() {
        if (undo.isEmpty()) { toast("Nothing to undo."); return }
        redo.add(Store.toJson(pattern))
        restore(undo.removeAt(undo.size - 1))
    }

    private fun redoStep() {
        if (redo.isEmpty()) { toast("Nothing to redo."); return }
        undo.add(Store.toJson(pattern))
        restore(redo.removeAt(redo.size - 1))
    }

    private fun clearAll() {
        if (pattern.channels.all { it.notes.isEmpty() }) return
        AlertDialog.Builder(this).setTitle("Clear all notes?")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Clear") { _, _ ->
                snapshot()
                for (ch in pattern.channels) ch.notes.clear()
                rack.invalidate()
                save()
                liveUpdate()
            }.show()
    }

    private fun togglePlay() {
        if (player.playing) stopPlay() else play()
    }

    private fun copyOfPattern(): Pattern = Store.fromJson(Store.toJson(pattern))

    private fun play() {
        val token = ++playToken
        player.stop()
        playBtn.set(Ic.STOP)
        val p = copyOfPattern()
        val looping = loop
        playBars = p.bars
        playBpm = p.bpm
        playLoop = looping
        liveDirty = false
        Thread {
            val r = Synth.render(p, !looping)
            val buf = r.interleaved()
            val stepSec = 60.0 / p.bpm / 4.0
            val loopFrames = if (looping) (p.totalSteps() * stepSec * SR).toInt() else 0
            runOnUiThread {
                if (token != playToken) return@runOnUiThread
                val ok = player.play(buf, loopFrames, 0) {
                    if (token == playToken) endPlayUi()
                }
                if (!ok) { toast("Could not start playback."); endPlayUi(); return@runOnUiThread }
                rack.postOnAnimation(object : Runnable {
                    override fun run() {
                        if (token != playToken || !player.playing) return
                        rack.playStep = player.positionFrames().toDouble() / SR / stepSec
                        rack.follow()
                        rack.invalidate()
                        rack.postOnAnimation(this)
                    }
                })
            }
        }.start()
    }

    /** Applies edits made while playing. Same timing swaps the audio in place, otherwise playback restarts. */
    private fun liveUpdate() {
        if (!player.playing) return
        if (pattern.bars != playBars || pattern.bpm != playBpm || loop != playLoop) { play(); return }
        if (liveBusy) { liveDirty = true; return }
        liveBusy = true
        val token = playToken
        val p = copyOfPattern()
        val looping = loop
        Thread {
            val buf = Synth.render(p, !looping).interleaved()
            runOnUiThread {
                liveBusy = false
                if (token != playToken || !player.playing) return@runOnUiThread
                player.swap(buf)
                if (liveDirty) { liveDirty = false; liveUpdate() }
            }
        }.start()
    }

    private fun stopPlay() {
        playToken++
        player.stop()
        endPlayUi()
    }

    private fun endPlayUi() {
        playBtn.set(Ic.PLAY)
        rack.playStep = -1.0
        rack.invalidate()
    }

    private fun stamp() = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())

    private class Saved(val where: String, val uri: Uri?)

    private fun saveToMusic(name: String, mime: String, bytes: ByteArray): Saved? {
        return try {
            if (Build.VERSION.SDK_INT >= 29) {
                val v = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                    put(MediaStore.MediaColumns.MIME_TYPE, mime)
                    put(MediaStore.MediaColumns.RELATIVE_PATH, "Music/Concerto Step Sequencer")
                }
                val uri = contentResolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, v) ?: return null
                contentResolver.openOutputStream(uri)?.use { it.write(bytes) } ?: return null
                Saved("Music/Concerto Step Sequencer/" + name, uri)
            } else {
                var f = File(File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC), "Concerto Step Sequencer"), name)
                try {
                    f.parentFile?.mkdirs()
                    f.writeBytes(bytes)
                } catch (e: Exception) {
                    f = File(getExternalFilesDir(Environment.DIRECTORY_MUSIC), name)
                    f.parentFile?.mkdirs()
                    f.writeBytes(bytes)
                }
                Saved(f.absolutePath, null)
            }
        } catch (e: Exception) {
            null
        }
    }

    private fun export(kind: Int) {
        if (pattern.channels.all { it.notes.isEmpty() }) { toast("Add some notes first."); return }
        val p = copyOfPattern()
        toast("Rendering...")
        Thread {
            val r = Synth.render(p, true)
            val name = "Sequence-" + stamp() + ".wav"
            val bytes = Files.wav(r.l, r.r)
            if (kind == 3) {
                // Send: hand the audio to Concerto through its private cache, so nothing is left in the Music folder.
                val out = try { File(PluginHost.dir(this), name).also { it.writeBytes(bytes) } } catch (e: Exception) { null }
                runOnUiThread {
                    if (out == null) { toast("Could not prepare the audio."); return@runOnUiThread }
                    val uri = PluginHost.uriFor(this, out)
                    setResult(RESULT_OK, Intent().apply {
                        data = uri
                        putExtra("com.concerto.extra.NAME", "Step sequence")
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    })
                    finish()
                }
                return@Thread
            }
            val saved = saveToMusic(name, "audio/wav", bytes)
            runOnUiThread {
                if (saved == null) { toast("Could not save the file."); return@runOnUiThread }
                toast("Saved " + saved.where)
                if (kind == 1) {
                    val u = saved.uri
                    if (u == null) toast("Sharing needs Android 10 or newer. Open the file from the Music folder.")
                    else {
                        val i = Intent(Intent.ACTION_SEND).apply {
                            type = "audio/wav"
                            putExtra(Intent.EXTRA_STREAM, u)
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        startActivity(Intent.createChooser(i, "Share audio"))
                    }
                }
            }
        }.start()
    }

    companion object {
        private const val REQ_FOLDER = 77
    }
}
