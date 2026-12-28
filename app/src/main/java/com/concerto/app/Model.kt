package com.concerto.app

import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.math.max
import kotlin.math.min

/** Engine sample rate. Set once when the app starts (see [ConcertoApp]); a new choice applies after a restart. */
var SR = 44100
    internal set

/** The rates the engine can run at, as shown in Preferences. */
val ENGINE_RATES = intArrayOf(44100, 48000)

/** Reads the saved rate choice and fixes SR for this process. Later calls do nothing, so SR never changes mid-run. */
private var rateLocked = false
fun lockEngineRate(saved: Int) {
    if (rateLocked) return
    rateLocked = true
    SR = if (saved in ENGINE_RATES) saved else 44100
}
const val PEAK_BLOCK = 64

object C {
    var BG = 0xFF14171F.toInt()
    var PANEL = 0xFF1C212B.toInt()
    var LANE = 0xFF171B24.toInt()
    var LINE = 0xFF2B3240.toInt()
    var TEXT = 0xFFE8ECF4.toInt()
    var DIM = 0xFF8A93A6.toInt()
    /** The track area stays dark in both themes. These are for things drawn on it. */
    var LANE_LINE = 0xFF2B3240.toInt()
    var LANE_TEXT = 0xFFE8ECF4.toInt()
    var LANE_DIM = 0xFF8A93A6.toInt()
    var CANVAS = 0xFF14171F.toInt()
    val ACC_DEFAULT = 0xFF5B8CFF.toInt()
    /** The accent colour. Set from the chosen accent in Preferences, or the default until one is chosen. */
    var ACC = ACC_DEFAULT
    var light = false
        private set
    /** Body text size from Preferences relative to the default of 12. Menus and labels scale with it. */
    var textScale = 1f
    /** High contrast: stronger text and line colors. */
    var highContrast = false

    /**
     * Maps a color written for the dark theme to the light theme. Greys are flipped (dark surfaces become
     * light ones); colors with real hue, like the accent and the effect purple, are left alone.
     */
    fun m(c: Int): Int {
        if (!light) return c
        val a = c ushr 24
        val r = (c shr 16) and 255
        val g = (c shr 8) and 255
        val b = c and 255
        if (maxOf(r, g, b) - minOf(r, g, b) > 40) return c
        fun f(v: Int) = (255 - v * 0.93f).toInt().coerceIn(0, 255)
        return (a shl 24) or (f(r) shl 16) or (f(g) shl 8) or f(b)
    }

    /** Text color for a label drawn on [fill]: white on a colored button, the normal text color on a grey one. */
    fun onFill(fill: Int): Int {
        val r = (fill shr 16) and 255
        val g = (fill shr 8) and 255
        val b = fill and 255
        return if (maxOf(r, g, b) - minOf(r, g, b) > 40) 0xFFFFFFFF.toInt() else TEXT
    }

    /** Switches the shared colors between the dark and light themes. */
    fun setLight(on: Boolean) {
        light = on
        if (on) {
            BG = 0xFFE9EBEF.toInt()
            PANEL = 0xFFF5F6F8.toInt()
            LANE = 0xFF272D4B.toInt()
            LINE = 0xFFCED1D8.toInt()
            TEXT = 0xFF14142B.toInt()
            DIM = 0xFF5A5E70.toInt()
            LANE_LINE = 0xFF3A4264.toInt()
            CANVAS = 0xFF222844.toInt()
            if (highContrast) { TEXT = 0xFF000000.toInt(); DIM = 0xFF262B36.toInt(); LINE = 0xFF6B7384.toInt() }
        } else {
            BG = 0xFF14171F.toInt()
            PANEL = 0xFF1C212B.toInt()
            LANE = 0xFF171B24.toInt()
            LINE = 0xFF2B3240.toInt()
            TEXT = 0xFFE8ECF4.toInt()
            DIM = 0xFF8A93A6.toInt()
            LANE_LINE = LINE
            CANVAS = BG
            if (highContrast) { TEXT = 0xFFFFFFFF.toInt(); DIM = 0xFFD2D8E6.toInt(); LINE = 0xFF7C869A.toInt() }
        }
    }
    val REC = 0xFFFF4D6A.toInt()
    val MUTE = 0xFFD9534F.toInt()
    val SOLO = 0xFFE0B030.toInt()
}

fun fmtBpm(b: Double): String =
    if (b % 1.0 == 0.0) b.toInt().toString() else String.format(Locale.US, "%.1f", b)

fun panLabel(p: Float): String {
    val v = Math.round(Math.abs(p) * 100)
    return if (v == 0) "C" else if (p < 0f) "L" + v else "R" + v
}

fun fmt(t: Double): String {
    val m = (t / 60).toInt()
    val s = t - m * 60
    return String.format(Locale.US, "%d:%05.2f", m, s)
}

/** Min and max per block of samples, used to draw waveforms fast at any zoom. */
fun buildPeaks(pcm: FloatArray): FloatArray {
    val blocks = (pcm.size + PEAK_BLOCK - 1) / PEAK_BLOCK
    val out = FloatArray(blocks * 2)
    for (b in 0 until blocks) {
        var mn = 0f
        var mx = 0f
        val s = b * PEAK_BLOCK
        val e = min(s + PEAK_BLOCK, pcm.size)
        for (i in s until e) {
            val v = pcm[i]
            if (v < mn) mn = v
            if (v > mx) mx = v
        }
        out[b * 2] = mn
        out[b * 2 + 1] = mx
    }
    return out
}

class Clip(
    val id: Int,
    val pcm: FloatArray,
    val name: String,
    start: Double,
    off: Double,
    dur: Double,
    val peaks: FloatArray = buildPeaks(pcm),
    val right: FloatArray? = null,
    val peaksR: FloatArray? = right?.let { buildPeaks(it) },
    color: Int = 0,
    /** The audio before Pitch and speed was applied, so Reset pitch and speed can bring it back. Not saved. */
    val orig: Clip? = null,
    pitch: Double = 0.0,
    speed: Double = 100.0,
    tempoLock: Boolean = false,
    group: Int = 0,
    gain: Float = 1f
) {
    /** Clips with the same non-zero group move together. 0 means not grouped. */
    @Volatile var group = group
    /** Clip gain as a multiplier. 1 is no change. Set with the Clip gain tool. */
    @Volatile var gain = gain
    @Volatile var color = color
    /** Pitch in semitones and speed in percent from the Pitch and speed dialog. */
    @Volatile var pitch = pitch
    @Volatile var speed = speed
    /** When true the clip is stretched along with project tempo changes. */
    @Volatile var tempoLock = tempoLock
    @Volatile var start = start
    @Volatile var off = off
    @Volatile var dur = dur
    val bufDur: Double get() = pcm.size.toDouble() / SR
    val stereo: Boolean get() = right != null

    fun copy(id: Int, start: Double, off: Double, dur: Double): Clip =
        Clip(id, pcm, name, start, off, dur, peaks, right, peaksR, color, orig, pitch, speed, tempoLock, group, gain)
}

/** The colours in the track menu. Clips are drawn in the track colour. */
object TrackColors {
    val NAMES = listOf("Blue", "Violet", "Magenta", "Red", "Orange", "Yellow", "Green", "Turquoise", "Cyan")
    val VALUES = intArrayOf(
        0xFF8FB4FF.toInt(), 0xFFB9A6FF.toInt(), 0xFFF2A9D4.toInt(), 0xFFF29A9A.toInt(), 0xFFFFB878.toInt(),
        0xFFFFE08A.toInt(), 0xFF9BDC8A.toInt(), 0xFF7FDCB4.toInt(), 0xFF7FD6E6.toInt()
    )
}

/** Track menu choices. VIZ is how the clips are drawn, FORMATS the stored sample format. */
object TrackOpts {
    const val VIZ_WAVE = 0
    const val VIZ_SPEC = 1
    const val VIZ_MULTI = 2
    const val VIZ_HALF = 3
    val VIZ_NAMES = listOf("Waveform", "Spectrogram", "Multi-view", "Half-wave")
    /** Vertical ruler formats: how amplitude is spread down the lane and labelled. */
    const val RULER_AMP = 0
    const val RULER_LIN_DB = 1
    const val RULER_LOG_DB = 2
    val RULER_NAMES = listOf("Linear (amp)", "Linear (dB)", "Logarithmic (dB)")
    /** The quietest level a Logarithmic (dB) lane shows. Anything below it sits on the zero line. */
    const val DB_RANGE = 60f
    const val VZOOM_MAX = 32f
    /** Where a sample value lands in the lane, 0 on the zero line to 1 at full height, for a ruler format. */
    fun shape(fmt: Int, v: Float): Float {
        if (fmt != RULER_LOG_DB) return v
        val a = Math.abs(v)
        if (a < 1e-6f) return 0f
        val s = ((20f * Math.log10(a.toDouble()).toFloat() + DB_RANGE) / DB_RANGE).coerceAtLeast(0f)
        return if (v < 0f) -s else s
    }
    val FORMAT_NAMES = listOf("16-bit PCM", "24-bit PCM", "32-bit Float")
    const val FORMAT_FLOAT = 2
    /** The format a new track starts with, from Preferences, Default sample format. */
    @Volatile var newFormat = FORMAT_FLOAT
    val RATES = intArrayOf(8000, 11025, 16000, 22050, 32000, 44100, 48000, 88200, 96000, 176400, 192000, 352800, 384000)
}

/** A label on a label track: a point when end equals start, or a region. */
class LabelItem(val id: Int, val start: Double, val end: Double, val text: String)

class Track(val id: Int, var name: String, var color: Int) {
    /** True for a label track. It holds [labels] and no audio. */
    @Volatile var isLabel = false
    val labels = CopyOnWriteArrayList<LabelItem>()
    @Volatile var vol = 1f
    @Volatile var pan = 0f
    @Volatile var mute = false
    @Volatile var solo = false
    @Volatile var viz = TrackOpts.VIZ_WAVE
    @Volatile var rulers = false
    /** Ruler format (TrackOpts.RULER_*) and the vertical zoom of the wave, 1 = whole lane. */
    @Volatile var rulerFmt = TrackOpts.RULER_AMP
    @Volatile var vZoom = 1f
    @Volatile var format = TrackOpts.newFormat
    @Volatile var rate = SR
    /** True for a track made with Stereo in the Add track menu: new audio on it is stereo. */
    @Volatile var stereo = false
    val clips = CopyOnWriteArrayList<Clip>()
    /** Live effects, run in order on this track. fxOn is the power button of the whole list. */
    val fx = CopyOnWriteArrayList<RtEffect>()
    @Volatile var fxOn = true
}

class ClipState(val clip: Clip, val start: Double, val off: Double, val dur: Double, val color: Int = clip.color, val group: Int = clip.group, val gain: Float = clip.gain)
class TrackState(
    val track: Track, val vol: Float, val pan: Float, val mute: Boolean, val solo: Boolean, val clips: List<ClipState>,
    val name: String = track.name, val color: Int = track.color, val viz: Int = track.viz,
    val rulers: Boolean = track.rulers, val rulerFmt: Int = track.rulerFmt, val vZoom: Float = track.vZoom, val format: Int = track.format, val rate: Int = track.rate, val stereo: Boolean = track.stereo,
    val fx: List<RtEffect> = track.fx.map { it.copy() }, val fxOn: Boolean = track.fxOn,
    val labels: List<LabelItem> = track.labels.toList()
)
class Snapshot(val tracks: List<TrackState>, val label: String = "Edit")

class Project {
    companion object {
        /** Told about every edit as it is saved for Undo, with its name. The app uses it to offer Undo after a delete. */
        var onCheckpoint: ((String) -> Unit)? = null
    }

    var nextId = 1
        private set
    @Volatile var revision = 0
        private set
    private val undoStack = ArrayList<Snapshot>()
    private val redoStack = ArrayList<Snapshot>()
    val tracks = CopyOnWriteArrayList<Track>()
    @Volatile var master = 1f
    /** Silences playback without touching the master level. Not saved with the project. */
    @Volatile var masterMute = false
    val masterFx = CopyOnWriteArrayList<RtEffect>()
    @Volatile var masterFxOn = true
    @Volatile var bpm = 120.0
    @Volatile var grid = false
    @Volatile var click = false
    /** Snap step. A key from [SnapUnits]. "1/4" is one beat in x/4 time. */
    @Volatile var snapUnit = "1/4"
    @Volatile var triplets = false
    /** Time signature, shown in the Music workspace. The beat is the note value at the bottom. */
    @Volatile var beatsPerBar = 4
    @Volatile var beatUnit = 4
    /** Title, artist, album and so on from the Track tags. Saved with the project and written into exported WAV files. */
    val meta = java.util.concurrent.ConcurrentHashMap<String, String>()
    private val colors = intArrayOf(
        TrackColors.VALUES[0], TrackColors.VALUES[1], TrackColors.VALUES[2],
        TrackColors.VALUES[7], TrackColors.VALUES[4]
    )

    fun newId() = nextId++

    fun touch() {
        revision++
    }

    fun beat(): Double = 60.0 / bpm

    fun bar(): Double = beat() * max(1, beatsPerBar)

    /** Length in seconds of one snap step. */
    fun snapStep(): Double {
        val whole = beat() * max(1, beatUnit)
        val f = SnapUnits.fraction(snapUnit)
        val s = when {
            snapUnit == "bar" -> bar()
            f > 0 -> whole / f * (if (triplets) 2.0 / 3.0 else 1.0)
            else -> SnapUnits.seconds(snapUnit)
        }
        return max(s, 1.0 / SR)
    }

    fun snapLabel(): String {
        val f = SnapUnits.fraction(snapUnit)
        return if (f > 0 && triplets) snapUnit + " T" else SnapUnits.label(snapUnit)
    }

    fun replace(
        newTracks: List<Track>, newMaster: Float, newNextId: Int,
        newBpm: Double = 120.0, newGrid: Boolean = false, newClick: Boolean = false,
        newMasterFx: List<RtEffect> = emptyList(), newMasterFxOn: Boolean = true,
        newBeatsPerBar: Int = 4, newBeatUnit: Int = 4,
        newMeta: Map<String, String> = emptyMap(),
        newSnapUnit: String = "1/4", newTriplets: Boolean = false
    ) {
        snapUnit = if (SnapUnits.valid(newSnapUnit)) newSnapUnit else "1/4"
        triplets = newTriplets
        meta.clear()
        meta.putAll(newMeta)
        beatsPerBar = newBeatsPerBar
        beatUnit = newBeatUnit
        masterFx.clear()
        masterFx.addAll(newMasterFx)
        masterFxOn = newMasterFxOn
        bpm = newBpm
        grid = newGrid
        click = newClick
        undoStack.clear()
        redoStack.clear()
        tracks.clear()
        tracks.addAll(newTracks)
        master = newMaster
        nextId = newNextId
        revision++
    }

    fun addTrack(): Track {
        // The first "Track N" that is not taken, so deleting a track never leaves two with one name.
        var n = tracks.size + 1
        while (tracks.any { it.name == "Track " + n }) n++
        val t = Track(newId(), "Track " + n, colors[tracks.size % colors.size])
        tracks.add(t)
        return t
    }

    /** Adds a label track below the others. */
    fun addLabelTrack(): Track {
        var n = 1
        while (tracks.any { it.name == "Label Track " + n }) n++
        val t = Track(newId(), "Label Track " + n, TrackColors.VALUES[5])
        t.isLabel = true
        tracks.add(t)
        return t
    }

    fun end(): Double {
        var m = 0.0
        for (t in tracks) for (c in t.clips) m = max(m, c.start + c.dur)
        return m
    }

    fun total(): Double = max(30.0, end() + 10.0)

    // ---- undo and redo ----
    fun snapshot(label: String = "Edit"): Snapshot = Snapshot(tracks.map { t ->
        TrackState(t, t.vol, t.pan, t.mute, t.solo, t.clips.map { ClipState(it, it.start, it.off, it.dur) })
    }, label)

    private fun restore(s: Snapshot) {
        val list = ArrayList<Track>()
        for (ts in s.tracks) {
            val t = ts.track
            t.vol = ts.vol
            t.pan = ts.pan
            t.mute = ts.mute
            t.solo = ts.solo
            t.name = ts.name
            t.color = ts.color
            t.viz = ts.viz
            t.rulers = ts.rulers
            t.rulerFmt = ts.rulerFmt
            t.vZoom = ts.vZoom
            t.format = ts.format
            t.rate = ts.rate
            t.stereo = ts.stereo
            t.fxOn = ts.fxOn
            t.fx.clear()
            t.fx.addAll(ts.fx.map { it.copy() })
            t.labels.clear()
            t.labels.addAll(ts.labels)
            val clips = ArrayList<Clip>()
            for (cs in ts.clips) {
                cs.clip.start = cs.start
                cs.clip.off = cs.off
                cs.clip.dur = cs.dur
                cs.clip.color = cs.color
                cs.clip.group = cs.group
                cs.clip.gain = cs.gain
                clips.add(cs.clip)
            }
            t.clips.clear()
            t.clips.addAll(clips)
            list.add(t)
        }
        tracks.clear()
        tracks.addAll(list)
    }

    /** Call right before an edit. */
    fun checkpoint(label: String = "Edit") {
        pushUndo(snapshot(label))
        onCheckpoint?.invoke(label)
    }

    /** Use when the state before an edit was captured earlier, for example at the start of a drag. */
    fun pushUndo(s: Snapshot) {
        undoStack.add(s)
        if (undoStack.size > 50) undoStack.removeAt(0)
        redoStack.clear()
        revision++
    }

    /** Names of every step in order: the edits already done, then the ones that can be redone. */
    fun historyLabels(): List<String> = undoStack.map { it.label } + redoStack.reversed().map { it.label }

    val undoCount: Int get() = undoStack.size
    val redoCount: Int get() = redoStack.size

    val canUndo: Boolean get() = undoStack.isNotEmpty()

    val canRedo: Boolean get() = redoStack.isNotEmpty()

    fun undo(): Boolean {
        if (undoStack.isEmpty()) return false
        val back = undoStack.removeAt(undoStack.size - 1)
        redoStack.add(snapshot(back.label))
        restore(back)
        revision++
        return true
    }

    fun redo(): Boolean {
        if (redoStack.isEmpty()) return false
        val fwd = redoStack.removeAt(redoStack.size - 1)
        undoStack.add(snapshot(fwd.label))
        restore(fwd)
        revision++
        return true
    }

    fun findClip(c: Clip?): Track? {
        if (c == null) return null
        return tracks.firstOrNull { c in it.clips }
    }
}

/** The snap choices in the dropdown next to Snap. */
object SnapUnits {
    val FRACTIONS = intArrayOf(2, 4, 8, 16, 32, 64, 128)
    /** key, menu label, step in seconds */
    val TIMES = listOf(
        Triple("sec", "Seconds", 1.0),
        Triple("dsec", "Deciseconds", 0.1),
        Triple("csec", "Centiseconds", 0.01),
        Triple("msec", "Milliseconds", 0.001),
        Triple("samples", "Samples", 0.0)
    )
    val VIDEO = listOf(
        Triple("v24", "Video frames (24 fps)", 1.0 / 24.0),
        Triple("v2997", "NTSC frames (29.97 fps)", 1001.0 / 30000.0),
        Triple("v30", "NTSC frames (30 fps)", 1.0 / 30.0),
        Triple("v25", "PAL frames (25 fps)", 1.0 / 25.0)
    )
    val CD = listOf(Triple("cdda", "CDDA frames (75 fps)", 1.0 / 75.0))

    /** 2 to 128 for keys like "1/16", otherwise 0. */
    fun fraction(key: String): Int =
        if (key.startsWith("1/")) key.substring(2).toIntOrNull()?.takeIf { it in FRACTIONS.toList() } ?: 0 else 0

    fun seconds(key: String): Double {
        if (key == "samples") return 1.0 / SR
        for (l in listOf(TIMES, VIDEO, CD)) for (t in l) if (t.first == key) return t.third
        return 1.0
    }

    fun label(key: String): String {
        if (key == "bar") return "Bar"
        if (fraction(key) > 0) return key
        return when (key) {
            "v24" -> "24 fps"
            "v2997" -> "NTSC 29.97 fps"
            "v30" -> "NTSC 30 fps"
            "v25" -> "PAL 25 fps"
            "cdda" -> "CDDA 75 fps"
            else -> TIMES.firstOrNull { it.first == key }?.second ?: "Bar"
        }
    }

    fun valid(key: String): Boolean =
        key == "bar" || fraction(key) > 0 || listOf(TIMES, VIDEO, CD).any { l -> l.any { it.first == key } }
}
