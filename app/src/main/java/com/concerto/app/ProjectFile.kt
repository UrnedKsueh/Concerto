package com.concerto.app

import org.json.JSONArray
import org.json.JSONObject
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.IdentityHashMap
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlin.math.max
import kotlin.math.min

class SavedProject(val json: String, val assets: List<Pair<Int, FloatArray>>)

class LoadedProject(
    val tracks: List<Track>, val master: Float, val nextId: Int,
    val bpm: Double = 120.0, val grid: Boolean = false, val click: Boolean = false,
    val masterFx: List<RtEffect> = emptyList(), val masterFxOn: Boolean = true,
    val beatsPerBar: Int = 4, val beatUnit: Int = 4,
    val meta: Map<String, String> = emptyMap(),
    val snapUnit: String = "1/4", val triplets: Boolean = false
)

object ProjectFile {
    const val EXT = ".cnp"
    private const val FORMAT = 1
    private const val JSON_ENTRY = "project.json"
    private const val AUDIO_DIR = "audio/"
    private const val DEFAULT_COLOR = 0xFF8FB4FF.toInt()

    fun capture(project: Project): SavedProject {
        val ids = IdentityHashMap<FloatArray, Int>()
        val assets = ArrayList<Pair<Int, FloatArray>>()
        val tracks = JSONArray()
        for (t in project.tracks) {
            val clips = JSONArray()
            for (c in t.clips) {
                var asset = ids[c.pcm]
                if (asset == null) {
                    asset = ids.size + 1
                    ids[c.pcm] = asset
                    assets.add(Pair(asset, c.pcm))
                }
                var assetR = 0
                val rt = c.right
                if (rt != null) {
                    assetR = ids[rt] ?: (ids.size + 1)
                    if (ids[rt] == null) {
                        ids[rt] = assetR
                        assets.add(Pair(assetR, rt))
                    }
                }
                var origA = 0
                var origAR = 0
                val oc = c.orig
                if (oc != null) {
                    origA = ids[oc.pcm] ?: (ids.size + 1)
                    if (ids[oc.pcm] == null) { ids[oc.pcm] = origA; assets.add(Pair(origA, oc.pcm)) }
                    val orr = oc.right
                    if (orr != null) {
                        origAR = ids[orr] ?: (ids.size + 1)
                        if (ids[orr] == null) { ids[orr] = origAR; assets.add(Pair(origAR, orr)) }
                    }
                }
                clips.put(
                    JSONObject()
                        .put("origAsset", origA)
                        .put("origAssetR", origAR)
                        .put("id", c.id)
                        .put("name", c.name)
                        .put("asset", asset)
                        .put("assetR", assetR)
                        .put("start", c.start)
                        .put("off", c.off)
                        .put("dur", c.dur)
                        .put("color", c.color)
                        .put("pitch", c.pitch)
                        .put("speed", c.speed)
                        .put("tempoLock", c.tempoLock)
                        .put("group", c.group)
                        .put("gain", c.gain.toDouble())
                )
            }
            val labelsJson = JSONArray()
            for (lb in t.labels) {
                labelsJson.put(JSONObject().put("id", lb.id).put("start", lb.start).put("end", lb.end).put("text", lb.text))
            }
            tracks.put(
                JSONObject()
                    .put("id", t.id)
                    .put("name", t.name)
                    .put("color", t.color)
                    .put("vol", t.vol.toDouble())
                    .put("pan", t.pan.toDouble())
                    .put("mute", t.mute)
                    .put("solo", t.solo)
                    .put("viz", t.viz)
                    .put("rulers", t.rulers)
                    .put("rulerFmt", t.rulerFmt)
                    .put("vZoom", t.vZoom.toDouble())
                    .put("trackFormat", t.format)
                    .put("trackRate", t.rate)
                    .put("stereoTrack", t.stereo)
                    .put("clips", clips)
                    .put("fx", RtFx.toJson(t.fx))
                    .put("fxOn", t.fxOn)
                    .put("isLabel", t.isLabel)
                    .put("labels", labelsJson)
            )
        }
        val metaJson = JSONObject()
        for ((k, v) in project.meta) metaJson.put(k, v)
        val root = JSONObject()
            .put("format", FORMAT)
            .put("rate", SR)
            .put("master", project.master.toDouble())
            .put("nextId", project.nextId)
            .put("bpm", project.bpm)
            .put("grid", project.grid)
            .put("click", project.click)
            .put("beatsPerBar", project.beatsPerBar)
            .put("beatUnit", project.beatUnit)
            .put("snapUnit", project.snapUnit)
            .put("triplets", project.triplets)
            .put("masterFx", RtFx.toJson(project.masterFx))
            .put("masterFxOn", project.masterFxOn)
            .put("meta", metaJson)
            .put("tracks", tracks)
        return SavedProject(root.toString(), assets)
    }

    private fun readMeta(o: JSONObject?): Map<String, String> {
        val m = HashMap<String, String>()
        if (o != null) for (k in o.keys()) m[k] = o.optString(k, "")
        return m
    }

    fun write(p: SavedProject, out: OutputStream) {
        val zip = ZipOutputStream(out.buffered(65536))
        zip.setLevel(Deflater.BEST_SPEED)
        zip.putNextEntry(ZipEntry(JSON_ENTRY))
        zip.write(p.json.toByteArray(Charsets.UTF_8))
        zip.closeEntry()
        val block = 16384
        val bb = ByteBuffer.allocate(block * 2).order(ByteOrder.LITTLE_ENDIAN)
        for ((id, pcm) in p.assets) {
            zip.putNextEntry(ZipEntry(AUDIO_DIR + id + ".pcm"))
            var i = 0
            while (i < pcm.size) {
                val n = min(block, pcm.size - i)
                bb.clear()
                for (k in 0 until n) bb.putShort(pcm16(pcm[i + k]))
                zip.write(bb.array(), 0, n * 2)
                i += n
            }
            zip.closeEntry()
        }
        zip.finish()
        zip.flush()
    }

    fun read(input: InputStream): LoadedProject {
        val zip = ZipInputStream(input.buffered(65536))
        var json: String? = null
        val audio = HashMap<Int, FloatArray>()
        while (true) {
            val e = zip.nextEntry ?: break
            val name = e.name
            if (name == JSON_ENTRY) {
                json = String(zip.readBytes(), Charsets.UTF_8)
            } else if (name.startsWith(AUDIO_DIR) && name.endsWith(".pcm")) {
                val id = name.substring(AUDIO_DIR.length, name.length - 4).toIntOrNull() ?: continue
                audio[id] = readPcm(zip)
            }
        }
        val text = json ?: throw IllegalArgumentException("Missing project data")
        val root = JSONObject(text)
        if (root.optInt("format", 0) !in 1..FORMAT) throw IllegalArgumentException("Unsupported format")

        val fileRate = root.optInt("rate", 44100)
        if (fileRate != SR && fileRate > 0) {
            for (k in audio.keys.toList()) {
                val a = audio[k] ?: continue
                audio[k] = TrackOps.resampleLinear(a, Math.round(a.size.toDouble() * SR / fileRate).toInt().coerceAtLeast(1))
            }
        }
        val peaks = HashMap<Int, FloatArray>()
        val tracks = ArrayList<Track>()
        var maxId = 0
        val ta = root.getJSONArray("tracks")
        for (i in 0 until ta.length()) {
            val tj = ta.getJSONObject(i)
            val t = Track(tj.getInt("id"), tj.optString("name", "Track " + (i + 1)), tj.optInt("color", DEFAULT_COLOR))
            t.vol = tj.optDouble("vol", 1.0).toFloat().coerceIn(0f, 1.5f)
            t.pan = tj.optDouble("pan", 0.0).toFloat().coerceIn(-1f, 1f)
            t.mute = tj.optBoolean("mute", false)
            t.solo = tj.optBoolean("solo", false)
            t.viz = tj.optInt("viz", TrackOpts.VIZ_WAVE).coerceIn(0, TrackOpts.VIZ_NAMES.size - 1)
            t.rulers = tj.optBoolean("rulers", false)
            t.rulerFmt = tj.optInt("rulerFmt", TrackOpts.RULER_AMP).coerceIn(0, TrackOpts.RULER_NAMES.size - 1)
            t.vZoom = tj.optDouble("vZoom", 1.0).toFloat().coerceIn(1f, TrackOpts.VZOOM_MAX)
            t.format = tj.optInt("trackFormat", TrackOpts.FORMAT_FLOAT).coerceIn(0, TrackOpts.FORMAT_NAMES.size - 1)
            val savedTrackRate = tj.optInt("trackRate", fileRate)
            t.rate = (if (savedTrackRate == fileRate) SR else savedTrackRate).coerceIn(1000, 400000)
            t.stereo = tj.optBoolean("stereoTrack", false)
            t.fxOn = tj.optBoolean("fxOn", true)
            t.isLabel = tj.optBoolean("isLabel", false)
            val la = tj.optJSONArray("labels")
            if (la != null) {
                for (j in 0 until la.length()) {
                    val lj = la.getJSONObject(j)
                    val ls = max(0.0, lj.optDouble("start", 0.0))
                    t.labels.add(LabelItem(lj.getInt("id"), ls, max(ls, lj.optDouble("end", ls)), lj.optString("text", "")))
                    maxId = max(maxId, lj.getInt("id"))
                }
            }
            t.fx.addAll(RtFx.fromJson(tj.optJSONArray("fx")))
            maxId = max(maxId, t.id)
            val ca = tj.optJSONArray("clips")
            if (ca != null) {
                for (j in 0 until ca.length()) {
                    val cj = ca.getJSONObject(j)
                    val asset = cj.getInt("asset")
                    val pcm = audio[asset] ?: continue
                    val assetR = cj.optInt("assetR", 0)
                    val rt = if (assetR > 0) audio[assetR]?.takeIf { it.size == pcm.size } else null
                    val bufDur = pcm.size.toDouble() / SR
                    val off = cj.optDouble("off", 0.0).coerceIn(0.0, bufDur)
                    val dur = min(cj.optDouble("dur", bufDur), bufDur - off)
                    if (dur < 0.001) continue
                    val start = max(0.0, cj.optDouble("start", 0.0))
                    val pk = peaks.getOrPut(asset) { buildPeaks(pcm) }
                    val pkR = if (rt != null) peaks.getOrPut(assetR) { buildPeaks(rt) } else null
                    val c0 = Clip(cj.getInt("id"), pcm, cj.optString("name", "Audio"), start, off, dur, pk, rt, pkR, cj.optInt("color", 0))
                    val oa = cj.optInt("origAsset", 0)
                    val origPcm = if (oa > 0) audio[oa] else null
                    val c = if (origPcm != null) {
                        val oar = cj.optInt("origAssetR", 0)
                        val origR = if (oar > 0) audio[oar]?.takeIf { it.size == origPcm.size } else null
                        val oc = Clip(c0.id, origPcm, c0.name, start, 0.0, origPcm.size.toDouble() / SR, right = origR, color = c0.color)
                        Clip(c0.id, c0.pcm, c0.name, c0.start, c0.off, c0.dur, c0.peaks, c0.right, c0.peaksR, c0.color, oc)
                    } else c0
                    c.pitch = cj.optDouble("pitch", 0.0)
                    c.speed = cj.optDouble("speed", 100.0)
                    c.tempoLock = cj.optBoolean("tempoLock", false)
                    c.group = cj.optInt("group", 0)
                    c.gain = cj.optDouble("gain", 1.0).toFloat().coerceIn(0f, 16f)
                    maxId = max(maxId, c.id)
                    t.clips.add(c)
                }
            }
            tracks.add(t)
        }
        val next = max(root.optInt("nextId", 1), maxId + 1)
        val bpm = root.optDouble("bpm", 120.0).coerceIn(30.0, 300.0)
        return LoadedProject(
            tracks, root.optDouble("master", 1.0).toFloat(), next,
            bpm, root.optBoolean("grid", false), root.optBoolean("click", false),
            RtFx.fromJson(root.optJSONArray("masterFx")), root.optBoolean("masterFxOn", true),
            root.optInt("beatsPerBar", 4).coerceIn(1, 32), root.optInt("beatUnit", 4).coerceIn(1, 32),
            readMeta(root.optJSONObject("meta")),
            root.optString("snapUnit", "1/4"), root.optBoolean("triplets", false)
        )
    }

    private fun readPcm(zip: InputStream): FloatArray {
        var out = FloatArray(SR * 10)
        var n = 0
        val buf = ByteArray(32768)
        var low = -1
        while (true) {
            val r = zip.read(buf)
            if (r < 0) break
            var i = 0
            while (i < r) {
                val b = buf[i].toInt()
                i++
                if (low < 0) {
                    low = b and 0xFF
                    continue
                }
                val s = ((b shl 8) or low).toShort()
                low = -1
                if (n == out.size) out = out.copyOf(out.size * 2)
                out[n++] = s / 32768f
            }
        }
        return out.copyOf(n)
    }
}
