package com.concerto.app.pianoroll

import com.concerto.app.R
import android.app.Activity
import com.concerto.app.PluginHost
import android.app.AlertDialog
import android.content.ContentValues
import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.MediaStore
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * A piano roll with its own wavetable synth. It works next to Concerto: Save WAV puts the audio in
 * Music/Concerto Piano Roll, where Concerto's Import audio can pick it up, and Save MIDI keeps the notes for other synths.
 * Hold a piano key and the note sustains while you hold it, and the sound editor's displays move with it.
 */
open class MainActivity : Activity(), SoundPanel.Host {
    /** True when this runs as a window floating over Concerto instead of a full screen app. */
    protected open val floating: Boolean get() = false

    private lateinit var roll: PianoRollView
    private lateinit var panel: SoundPanel
    private lateinit var dock: TextView
    private lateinit var playBtn: TextView
    private lateinit var loopBtn: TextView
    private lateinit var bpmBtn: TextView
    private lateinit var barsBtn: TextView
    private lateinit var snapBtn: TextView
    private lateinit var lenBtn: TextView
    private val player = Player()
    private var pattern = Pattern()
    private var loop = false
    private var playToken = 0
    private val undo = ArrayList<String>()
    private val redo = ArrayList<String>()
    private val snaps = listOf("1/4" to 1.0, "1/8" to 0.5, "1/16" to 0.25, "1/32" to 0.125)
    private var snapIdx = 2
    private val lens = listOf("Last used" to 0.0, "1/32" to 0.125, "1/16" to 0.25, "1/8" to 0.5, "1/4" to 1.0, "1/2" to 2.0, "1 bar" to 4.0)
    private var lenIdx = 0
    private val handler = Handler(Looper.getMainLooper())
    private val saveRun = Runnable { save() }
    private val rerenderRun = Runnable { if (player.playing) play(true) }

    // Notes you play by holding a key (or pressing a note in the roll), and the animation that follows them.
    private val live = LiveSynth()
    private val vis = Synth.Vis()
    private var heldHandle: LiveSynth.Handle? = null
    private var liveNote = -1
    private var liveOnAt = 0L
    private var liveOffAt = -1L
    private var visRunning = false
    private val visLoop = object : Runnable {
        override fun run() {
            if (updateVisuals()) roll.postOnAnimation(this)
            else {
                visRunning = false
                panel.live(null)
            }
        }
    }

    /** True when the plugin window is stretched wide instead of docked narrow beside Concerto. */
    private var dockWide = false

    /** True when Concerto started this app as a plugin and is waiting for audio. */
    private val asPlugin: Boolean get() = intent?.action == "com.concerto.action.PLUGIN"

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences("pr", MODE_PRIVATE)
        val saved = prefs.getString("pattern", null)
        if (saved != null) try { pattern = Store.fromJson(saved) } catch (e: Exception) { }
        snapIdx = prefs.getInt("snap", 2).coerceIn(0, snaps.size - 1)
        lenIdx = prefs.getInt("notelen", 0).coerceIn(0, lens.size - 1)
        dockWide = prefs.getBoolean("dockwide", false)
        // Started from Concerto with a tempo: use it for a fresh pattern.
        val hostBpm = intent?.getDoubleExtra("com.concerto.extra.BPM", 0.0) ?: 0.0
        if (asPlugin && hostBpm >= 30.0 && pattern.notes.isEmpty()) pattern.bpm = Math.round(hostBpm).toInt().coerceIn(30, 300)

        // Build the wavetables in the background so the sound editor opens without a pause.
        val warm = pattern.patch
        Thread {
            try {
                Wavetables.get(warm.oscA.table)
                if (warm.oscB.on) Wavetables.get(warm.oscB.table)
                Wavetables.get(0)   // a voice always loads this one for an oscillator that is switched off
            } catch (e: Exception) { }
        }.start()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(C.BG)
        }
        if (floating) {
            // Docked to the right edge, so only the left corners are rounded.
            root.background = GradientDrawable().apply {
                setColor(C.BG)
                val rad = dp(16).toFloat()
                cornerRadii = floatArrayOf(rad, rad, 0f, 0f, 0f, 0f, rad, rad)
            }
            root.clipToOutline = true
        } else root.fitsSystemWindows = true

        // Row 1: the things you do all the time.
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(C.PANEL)
            setPadding(dp(8), dp(6), dp(2), dp(6))
        }
        if (asPlugin) top.put(btn("✕") { setResult(RESULT_CANCELED); finish() })
        playBtn = btn("▶ Play", C.ACC) { togglePlay() }
        playBtn.minWidth = dp(92)
        top.put(playBtn)
        loopBtn = btn("⟲ Loop") { loop = !loop; styleLoop(); if (player.playing) play(true) }
        top.put(loopBtn)
        if (floating) top.put(btn("⇔") { toggleDock() })
        top.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        val narrowDock = floating && dockWidthPx() / resources.displayMetrics.density < 520f
        if (asPlugin) top.put(btn(if (narrowDock) "Send" else "Send to Concerto", C.GO) { export(3) })
        else top.put(btn("Export ▾") { exportMenu(it) })
        if (asPlugin) top.put(btn("⋯") { exportMenu(it) })
        root.addView(top)

        // Row 2: tempo, grid and editing tools. It scrolls sideways when there is not enough room.
        bpmBtn = btn("") { numberDialog("Tempo (BPM)", pattern.bpm, 30, 300) { snapshot(); pattern.bpm = it; refreshLabels(); stopPlay() } }
        barsBtn = btn("") { numberDialog("Length in bars", pattern.bars, 1, 32) { snapshot(); pattern.bars = it; pattern.fit(); roll.invalidate(); refreshLabels(); stopPlay() } }
        snapBtn = btn("") { snapMenu(it) }
        lenBtn = btn("") { lenMenu(it) }
        val tools = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            setBackgroundColor(C.PANEL)
        }
        val toolRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), 0, dp(2), dp(6))
        }
        for (v in listOf(
            bpmBtn, barsBtn, snapBtn, lenBtn,
            btn("↶") { undoStep() },
            btn("↷") { redoStep() },
            btn("Delete") { if (!roll.deleteSelected()) toast("Tap a note to select it first.") },
            btn("Len −") { if (!roll.changeSelectedLength(-1)) toast("Tap a note to select it first.") },
            btn("Len +") { if (!roll.changeSelectedLength(1)) toast("Tap a note to select it first.") },
            btn("Zoom −") { roll.zoom(0.8f) },
            btn("Zoom +") { roll.zoom(1.25f) }
        )) toolRow.put(v)
        tools.addView(toolRow)
        root.addView(tools)

        roll = PianoRollView(this)
        roll.pattern = pattern
        roll.snap = snaps[snapIdx].second
        roll.noteLen = lens[lenIdx].second
        roll.onBeforeEdit = { snapshot() }
        roll.onEdited = { save() }
        roll.onPreview = { p -> preview(p) }
        roll.onHoldOn = { p -> holdOn(p) }
        roll.onHoldOff = { holdOff() }
        root.addView(roll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        // The sound editor docks under the roll. When it is closed, one slim bar shows the sound and opens it.
        panel = SoundPanel(this, this)
        panel.visibility = View.GONE
        root.addView(panel, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1.15f))
        dock = TextView(this).apply {
            textSize = 13f
            setTextColor(C.BLUE)
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            letterSpacing = 0.06f
            gravity = Gravity.CENTER_VERTICAL
            minHeight = dp(46)
            setPadding(dp(14), 0, dp(14), 0)
            setBackgroundColor(C.PANEL)
            setOnClickListener { showPanel() }
        }
        root.addView(dock, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        setContentView(root)
        if (floating) {
            setFinishOnTouchOutside(false)
            sizeFloating()
            // Slides in from the right edge, with Concerto left showing beside it.
            overridePendingTransition(R.anim.side_in, R.anim.stay)
        }
        styleLoop()
        refreshLabels()
        if (!prefs.getBoolean("hint04", false)) {
            prefs.edit().putBoolean("hint04", true).apply()
            Toast.makeText(this, "Tap to add a note. Hold and drag to set its length. Open Sound to shape the wavetable.", Toast.LENGTH_LONG).show()
        }
    }

    /**
     * How wide the docked window is. On a wide screen it takes about half and leaves Concerto's timeline showing, and the
     * button in the top bar stretches it wider. On a phone held upright there is no room for that, so it takes nearly all of it.
     */
    private fun dockWidthPx(): Int {
        val m = resources.displayMetrics
        if (m.widthPixels / m.density < 600f) return (m.widthPixels * 0.92f).toInt()
        val frac = if (dockWide) 0.86f else 0.56f
        return Math.min(m.widthPixels, Math.max((m.widthPixels * frac).toInt(), (440 * m.density).toInt()))
    }

    /** Docks to the right edge, full height, with Concerto left clear and not dimmed so its timeline can still be seen. */
    private fun sizeFloating() {
        window.setLayout(dockWidthPx(), ViewGroup.LayoutParams.MATCH_PARENT)
        window.setGravity(Gravity.RIGHT or Gravity.TOP)
        window.setDimAmount(0f)
        window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        // Touches beside the window go on to Concerto.
        window.addFlags(WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL)
    }

    private fun toggleDock() {
        dockWide = !dockWide
        getSharedPreferences("pr", MODE_PRIVATE).edit().putBoolean("dockwide", dockWide).apply()
        sizeFloating()
    }

    override fun finish() {
        super.finish()
        if (floating) overridePendingTransition(R.anim.stay, R.anim.side_out)
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        if (floating) sizeFloating()
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(rerenderRun)
        handler.removeCallbacks(saveRun)
        stopPlay()
        holdOff()
        live.shutdown()
        liveNote = -1
        save()
    }

    // ---- toolbar helpers ----

    private fun btn(label: String, fill: Int = C.PANEL2, click: (View) -> Unit): TextView = TextView(this).apply {
        text = label
        textSize = 13f
        setTextColor(if (fill == C.ACC || fill == C.GO) 0xFF0B0D12.toInt() else C.TEXT)
        gravity = Gravity.CENTER
        setPadding(dp(12), 0, dp(12), 0)
        minWidth = dp(42)
        minHeight = dp(38)
        background = rippleBg(fill, dp(8).toFloat())
        setOnClickListener(click)
    }

    private fun LinearLayout.put(v: View) {
        addView(v, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(6) })
    }

    private fun styleLoop() {
        loopBtn.background = rippleBg(if (loop) C.ACC else C.PANEL2, dp(8).toFloat())
        loopBtn.setTextColor(if (loop) 0xFF0B0D12.toInt() else C.TEXT)
    }

    private fun refreshLabels() {
        bpmBtn.text = "♩ " + pattern.bpm
        barsBtn.text = pattern.bars.toString() + (if (pattern.bars == 1) " bar" else " bars")
        snapBtn.text = "Snap " + snaps[snapIdx].first
        lenBtn.text = "Note " + lens[lenIdx].first
        dock.text = "SOUND   ·   " + pattern.patch.name + "     ▲"
        panel.setPresetLabel(pattern.patch.name)
    }

    private fun save() {
        getSharedPreferences("pr", MODE_PRIVATE).edit()
            .putString("pattern", Store.toJson(pattern)).putInt("snap", snapIdx).putInt("notelen", lenIdx).apply()
    }

    private fun saveLater() {
        handler.removeCallbacks(saveRun)
        handler.postDelayed(saveRun, 600)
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
                if (v == null) toast("Enter a number.") else { set(v.coerceIn(min, max)); save() }
            }.show()
    }

    private fun snapMenu(anchor: View) {
        val m = PopupMenu(this, anchor)
        snaps.forEachIndexed { i, s -> m.menu.add(0, i, i, (if (i == snapIdx) "✓ " else "") + s.first) }
        m.setOnMenuItemClickListener {
            snapIdx = it.itemId
            roll.snap = snaps[snapIdx].second
            refreshLabels()
            save()
            true
        }
        m.show()
    }

    /** Length given to a note when it is placed with a tap. */
    private fun lenMenu(anchor: View) {
        val m = PopupMenu(this, anchor)
        lens.forEachIndexed { i, s -> m.menu.add(0, i, i, (if (i == lenIdx) "✓ " else "") + s.first) }
        m.setOnMenuItemClickListener {
            lenIdx = it.itemId
            roll.noteLen = lens[lenIdx].second
            refreshLabels()
            save()
            true
        }
        m.show()
    }

    private fun exportMenu(anchor: View) {
        val m = PopupMenu(this, anchor)
        m.menu.add(0, 0, 0, "Save WAV")
        m.menu.add(0, 1, 1, "Share WAV")
        m.menu.add(0, 2, 2, "Save MIDI")
        m.menu.add(0, 9, 3, "Clear all notes")
        m.setOnMenuItemClickListener {
            if (it.itemId == 9) clearAll() else export(it.itemId)
            true
        }
        m.show()
    }

    // ---- sound editor (SoundPanel.Host) ----

    private fun showPanel() {
        panel.visibility = View.VISIBLE
        dock.visibility = View.GONE
        panel.refresh()
    }

    override fun hidePanel() {
        panel.visibility = View.GONE
        dock.visibility = View.VISIBLE
        save()
    }

    override fun patch(): Patch = pattern.patch

    override fun beforeChange() = snapshot()

    override fun changed() {
        val p = pattern.patch
        if (p.name != "Custom") {
            p.name = "Custom"
            refreshLabels()
        }
        saveLater()
    }

    override fun released() {
        save()
        if (player.playing) {
            // Hear the change in the running pattern, from where it is now.
            handler.removeCallbacks(rerenderRun)
            handler.postDelayed(rerenderRun, 350)
        } else preview(60)
    }

    override fun loadPreset(i: Int) {
        snapshot()
        pattern.patch = Patch.PRESETS[i].copy()
        refreshLabels()
        panel.refresh()
        save()
        if (player.playing) {
            handler.removeCallbacks(rerenderRun)
            handler.postDelayed(rerenderRun, 150)
        } else preview(60)
    }

    override fun testNote() = preview(60)

    /** A short test note with the current sound. */
    private fun preview(pitch: Int) {
        holdOn(pitch)
        val h = heldHandle
        handler.postDelayed({ if (heldHandle === h) holdOff() }, 450)
    }

    /** A key goes down: the note sounds and keeps sounding, following the sustain of Env 1, until holdOff. */
    private fun holdOn(pitch: Int) {
        heldHandle?.let { live.noteOff(it) }
        heldHandle = live.noteOn(pattern.patch, pitch, 100, pattern.bpm)
        liveNote = pitch
        liveOnAt = SystemClock.uptimeMillis()
        liveOffAt = -1L
        startVisuals()
    }

    /** The key comes up: the note goes into its release. */
    private fun holdOff() {
        heldHandle?.let { live.noteOff(it) }
        heldHandle = null
        if (liveNote >= 0 && liveOffAt < 0L) liveOffAt = SystemClock.uptimeMillis()
    }

    // ---- moving displays ----

    private fun startVisuals() {
        if (visRunning) return
        visRunning = true
        roll.postOnAnimation(visLoop)
    }

    /**
     * Works out what the synth is doing right now, from the key you hold or else from the notes under the playhead,
     * and hands it to the sound editor to draw. Returns false when there is nothing left to animate.
     */
    private fun updateVisuals(): Boolean {
        val pt = pattern.patch
        if (liveNote >= 0) {
            val now = SystemClock.uptimeMillis()
            val t = (now - liveOnAt) / 1000.0
            val gateT = if (liveOffAt < 0L) -1.0 else (liveOffAt - liveOnAt) / 1000.0
            val sinceOff = if (liveOffAt < 0L) 0.0 else (now - liveOffAt) / 1000.0
            if (sinceOff <= pt.amp.r + 0.05) {
                Synth.visual(pt, liveNote, 100, t, gateT, vis)
                panel.live(vis)
                return true
            }
            liveNote = -1
        }
        if (player.playing && roll.playBeat >= 0.0) {
            val spb = 60.0 / pattern.bpm
            val beat = roll.playBeat
            val relBeats = pt.amp.r / spb
            var best: Note? = null
            for (n in pattern.notes) {
                if (beat >= n.start && beat < n.start + n.len + relBeats) {
                    if (best == null || n.start > best.start) best = n
                }
            }
            if (best != null) {
                Synth.visual(pt, best.pitch, best.vel, (beat - best.start) * spb, best.len * spb, vis)
                panel.live(vis)
            } else panel.live(null)
            return true
        }
        return false
    }

    // ---- undo ----

    private fun snapshot() {
        undo.add(Store.toJson(pattern))
        if (undo.size > 60) undo.removeAt(0)
        redo.clear()
    }

    private fun restore(json: String) {
        pattern = Store.fromJson(json)
        roll.pattern = pattern
        refreshLabels()
        panel.refresh()
        save()
        stopPlay()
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
        if (pattern.notes.isEmpty()) return
        AlertDialog.Builder(this).setTitle("Clear all notes?")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Clear") { _, _ ->
                snapshot()
                pattern.notes.clear()
                roll.selected = null
                roll.invalidate()
                save()
                stopPlay()
            }.show()
    }

    // ---- playback ----

    private fun togglePlay() {
        if (player.playing) stopPlay() else play()
    }

    private fun copyOfPattern(): Pattern = Store.fromJson(Store.toJson(pattern))

    /**
     * Renders the pattern first, then plays it. Edits made while it plays are heard the next time.
     * keepPos carries on from where playback is now, used when the sound changes while it plays.
     */
    private fun play(keepPos: Boolean = false) {
        val token = ++playToken
        val resume = if (keepPos && player.playing) player.positionFrames() else -1
        player.stop()
        playBtn.text = "■ Stop"
        val p = copyOfPattern()
        val startBeat = roll.startBeat
        val looping = loop
        Thread {
            // When looping, the echo and reverb tails are folded onto the start so the loop has no gap.
            val r = if (looping) Synth.render(p, true, true) else Synth.render(p, true)
            val buf = r.interleaved()
            val loopFrames = if (looping) r.l.size else 0
            val startFrame = if (resume >= 0) resume else (startBeat * 60.0 / p.bpm * SR).toInt()
            runOnUiThread {
                if (token != playToken) return@runOnUiThread
                val ok = player.play(buf, loopFrames, startFrame) {
                    if (token == playToken) endPlayUi()
                }
                if (!ok) { toast("Could not start playback."); endPlayUi(); return@runOnUiThread }
                startVisuals()
                roll.postOnAnimation(object : Runnable {
                    override fun run() {
                        if (token != playToken || !player.playing) return
                        val beat = player.positionFrames().toDouble() / SR * p.bpm / 60.0
                        roll.playBeat = beat
                        roll.follow(beat)
                        roll.invalidate()
                        roll.postOnAnimation(this)
                    }
                })
            }
        }.start()
    }

    private fun stopPlay() {
        playToken++
        player.stop()
        endPlayUi()
    }

    private fun endPlayUi() {
        playBtn.text = "▶ Play"
        roll.playBeat = -1.0
        roll.invalidate()
    }

    // ---- export ----

    private fun stamp() = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())

    private class Saved(val where: String, val uri: Uri?)

    private fun saveToMusic(name: String, mime: String, bytes: ByteArray): Saved? {
        return try {
            if (Build.VERSION.SDK_INT >= 29) {
                val v = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                    put(MediaStore.MediaColumns.MIME_TYPE, mime)
                    put(MediaStore.MediaColumns.RELATIVE_PATH, "Music/Concerto Piano Roll")
                }
                val uri = contentResolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, v) ?: return null
                contentResolver.openOutputStream(uri)?.use { it.write(bytes) } ?: return null
                Saved("Music/Concerto Piano Roll/" + name, uri)
            } else {
                var f = File(File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC), "Concerto Piano Roll"), name)
                try {
                    f.parentFile?.mkdirs()
                    f.writeBytes(bytes)
                } catch (e: Exception) {
                    // No permission to write to the shared Music folder on older Android: use the app's own folder.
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

    /** kind: 0 save WAV, 1 save WAV and open the share sheet, 2 save MIDI, 3 send the WAV back to Concerto. */
    private fun export(kind: Int) {
        if (pattern.notes.isEmpty()) { toast("Add some notes first."); return }
        val p = copyOfPattern()
        toast(if (kind == 2) "Saving MIDI..." else "Rendering...")
        Thread {
            val name: String
            val mime: String
            val bytes: ByteArray
            if (kind == 2) {
                name = "Pattern-" + stamp() + ".mid"
                mime = "audio/midi"
                bytes = Files.midi(p)
            } else {
                val r = Synth.render(p, true)
                name = "Pattern-" + stamp() + ".wav"
                mime = "audio/wav"
                bytes = Files.wav(r.l, r.r)
            }
            if (kind == 3) {
                // Send: hand the audio to Concerto through its private cache, so nothing is left in the Music folder.
                val out = try { File(PluginHost.dir(this), name).also { it.writeBytes(bytes) } } catch (e: Exception) { null }
                runOnUiThread {
                    if (out == null) { toast("Could not prepare the audio."); return@runOnUiThread }
                    val uri = PluginHost.uriFor(this, out)
                    setResult(RESULT_OK, Intent().apply {
                        data = uri
                        putExtra("com.concerto.extra.NAME", "Piano roll")
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    })
                    finish()
                }
                return@Thread
            }
            val saved = saveToMusic(name, mime, bytes)
            runOnUiThread {
                if (saved == null) { toast("Could not save the file."); return@runOnUiThread }
                toast("Saved " + saved.where)
                if (kind == 1) {
                    val u = saved.uri
                    if (u == null) toast("Sharing needs Android 10 or newer. Open the file from the Music folder.")
                    else {
                        val i = Intent(Intent.ACTION_SEND).apply {
                            type = mime
                            putExtra(Intent.EXTRA_STREAM, u)
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        startActivity(Intent.createChooser(i, "Share audio"))
                    }
                }
            }
        }.start()
    }
}
