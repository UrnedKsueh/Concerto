package com.concerto.app.pianoroll

import org.json.JSONArray
import org.json.JSONObject

/** Saves and loads a pattern as JSON (used for autosave and undo). Reads the older version 0.3 sounds too. */
object Store {
    private fun fl(o: JSONObject, k: String, d: Float): Float = o.optDouble(k, d.toDouble()).toFloat()

    private fun oscToJson(o: Osc): JSONObject = JSONObject()
        .put("on", o.on).put("table", o.table).put("pos", o.pos.toDouble())
        .put("warp", o.warp).put("warpAmt", o.warpAmt.toDouble()).put("level", o.level.toDouble())
        .put("oct", o.oct).put("semi", o.semi).put("fine", o.fine.toDouble())
        .put("voices", o.voices).put("detune", o.detune.toDouble()).put("width", o.width.toDouble()).put("pan", o.pan.toDouble())

    private fun oscFromJson(j: JSONObject?, d: Osc): Osc {
        if (j == null) return d
        return Osc(
            j.optBoolean("on", d.on),
            j.optInt("table", d.table).coerceIn(0, Wavetables.NAMES.size - 1),
            fl(j, "pos", d.pos).coerceIn(0f, 1f),
            j.optInt("warp", d.warp).coerceIn(0, Patch.WARPS.size - 1),
            fl(j, "warpAmt", d.warpAmt).coerceIn(0f, 1f),
            fl(j, "level", d.level).coerceIn(0f, 1f),
            j.optInt("oct", d.oct).coerceIn(-3, 3),
            j.optInt("semi", d.semi).coerceIn(-12, 12),
            fl(j, "fine", d.fine).coerceIn(-100f, 100f),
            j.optInt("voices", d.voices).coerceIn(1, 7),
            fl(j, "detune", d.detune).coerceIn(0f, 60f),
            fl(j, "width", d.width).coerceIn(0f, 1f),
            fl(j, "pan", d.pan).coerceIn(-1f, 1f)
        )
    }

    private fun envToJson(e: Env): JSONObject = JSONObject()
        .put("a", e.a.toDouble()).put("d", e.d.toDouble()).put("s", e.s.toDouble()).put("r", e.r.toDouble())

    private fun envInto(j: JSONObject?, e: Env) {
        if (j == null) return
        e.set(fl(j, "a", e.a), fl(j, "d", e.d), fl(j, "s", e.s), fl(j, "r", e.r))
    }

    fun patchToJson(p: Patch): JSONObject {
        val mods = JSONArray()
        for (m in p.mods) mods.put(JSONArray().put(m.src).put(m.dst).put(m.amt.toDouble()))
        return JSONObject()
            .put("name", p.name)
            .put("oscA", oscToJson(p.oscA)).put("oscB", oscToJson(p.oscB))
            .put("sub", p.sub.toDouble()).put("noise", p.noise.toDouble())
            .put("amp", envToJson(p.amp)).put("env2", envToJson(p.env2))
            .put("fType", p.fType).put("cutoff", p.cutoff.toDouble()).put("res", p.res.toDouble())
            .put("drive", p.drive.toDouble()).put("envAmt", p.envAmt.toDouble()).put("keytrack", p.keytrack.toDouble())
            .put("lfo1", JSONArray().put(p.lfo1.shape).put(p.lfo1.rate.toDouble()))
            .put("lfo2", JSONArray().put(p.lfo2.shape).put(p.lfo2.rate.toDouble()))
            .put("mods", mods)
            .put("chorus", p.chorus.toDouble()).put("delayMix", p.delayMix.toDouble()).put("delayDiv", p.delayDiv)
            .put("delayFb", p.delayFb.toDouble()).put("reverbMix", p.reverbMix.toDouble()).put("reverbSize", p.reverbSize.toDouble())
            .put("volume", p.volume.toDouble())
    }

    fun patchFromJson(j: JSONObject?): Patch {
        val p = Patch()
        if (j == null) return p
        if (!j.has("oscA")) return legacyPatch(j)
        p.name = j.optString("name", p.name)
        val a = oscFromJson(j.optJSONObject("oscA"), p.oscA)
        val b = oscFromJson(j.optJSONObject("oscB"), p.oscB)
        copyOsc(a, p.oscA); copyOsc(b, p.oscB)
        p.sub = fl(j, "sub", p.sub).coerceIn(0f, 1f)
        p.noise = fl(j, "noise", p.noise).coerceIn(0f, 1f)
        envInto(j.optJSONObject("amp"), p.amp)
        envInto(j.optJSONObject("env2"), p.env2)
        p.fType = j.optInt("fType", p.fType).coerceIn(0, Patch.FILTERS.size - 1)
        p.cutoff = fl(j, "cutoff", p.cutoff).coerceIn(20f, 20000f)
        p.res = fl(j, "res", p.res).coerceIn(0f, 1f)
        p.drive = fl(j, "drive", p.drive).coerceIn(0f, 1f)
        p.envAmt = fl(j, "envAmt", p.envAmt).coerceIn(-5f, 5f)
        p.keytrack = fl(j, "keytrack", p.keytrack).coerceIn(0f, 1f)
        lfoInto(j.optJSONArray("lfo1"), p.lfo1)
        lfoInto(j.optJSONArray("lfo2"), p.lfo2)
        val ms = j.optJSONArray("mods")
        if (ms != null) for (i in 0 until minOf(ms.length(), p.mods.size)) {
            val m = ms.optJSONArray(i) ?: continue
            p.mods[i].set(
                m.optInt(0, 0).coerceIn(0, Patch.SRC.size - 1),
                m.optInt(1, 0).coerceIn(0, Patch.DST.size - 1),
                m.optDouble(2, 0.0).toFloat().coerceIn(-1f, 1f)
            )
        }
        p.chorus = fl(j, "chorus", p.chorus).coerceIn(0f, 1f)
        p.delayMix = fl(j, "delayMix", p.delayMix).coerceIn(0f, 1f)
        p.delayDiv = j.optInt("delayDiv", p.delayDiv).coerceIn(0, Patch.DELAY_DIVS.size - 1)
        p.delayFb = fl(j, "delayFb", p.delayFb).coerceIn(0f, 0.92f)
        p.reverbMix = fl(j, "reverbMix", p.reverbMix).coerceIn(0f, 1f)
        p.reverbSize = fl(j, "reverbSize", p.reverbSize).coerceIn(0f, 1f)
        p.volume = fl(j, "volume", p.volume).coerceIn(0f, 1f)
        return p
    }

    private fun copyOsc(s: Osc, d: Osc) {
        d.on = s.on; d.table = s.table; d.pos = s.pos; d.warp = s.warp; d.warpAmt = s.warpAmt; d.level = s.level
        d.oct = s.oct; d.semi = s.semi; d.fine = s.fine; d.voices = s.voices; d.detune = s.detune; d.width = s.width; d.pan = s.pan
    }

    private fun lfoInto(a: JSONArray?, l: Lfo) {
        if (a == null) return
        l.shape = a.optInt(0, l.shape).coerceIn(0, Patch.LFO_SHAPES.size - 1)
        l.rate = a.optDouble(1, l.rate.toDouble()).toFloat().coerceIn(0.05f, 20f)
    }

    /** The plain subtractive sound of version 0.3, mapped onto the first wavetable (sine, triangle, saw, square). */
    private fun legacyPatch(j: JSONObject): Patch {
        val p = Patch()
        p.name = j.optString("name", p.name)
        val wave = j.optInt("wave", 2).coerceIn(0, 3)
        p.oscA.table = 0
        p.oscA.pos = floatArrayOf(0f, 1f / 3f, 2f / 3f, 1f)[wave]
        p.oscA.level = 1f
        p.oscA.voices = j.optInt("voices", 3).coerceIn(1, 7)
        p.oscA.detune = fl(j, "detune", 12f).coerceIn(0f, 60f)
        p.oscA.width = fl(j, "width", 0.7f).coerceIn(0f, 1f)
        p.sub = fl(j, "sub", 0f).coerceIn(0f, 1f)
        p.noise = fl(j, "noise", 0f).coerceIn(0f, 1f)
        p.amp.set(fl(j, "attack", 0.003f), fl(j, "decay", 0.25f), fl(j, "sustain", 0f), fl(j, "release", 0.25f))
        p.env2.set(p.amp.a, p.amp.d, p.amp.s, p.amp.r)
        p.cutoff = fl(j, "cutoff", 1800f).coerceIn(20f, 20000f)
        p.res = fl(j, "res", 0.25f).coerceIn(0f, 1f)
        p.envAmt = fl(j, "envAmt", 2.5f).coerceIn(-5f, 5f)
        p.volume = fl(j, "volume", 0.6f).coerceIn(0f, 1f)
        return p
    }

    fun toJson(p: Pattern): String {
        val ns = JSONArray()
        for (n in p.notes) ns.put(JSONArray().put(n.pitch).put(n.start).put(n.len).put(n.vel))
        return JSONObject().put("bpm", p.bpm).put("bars", p.bars).put("notes", ns).put("patch", patchToJson(p.patch)).toString()
    }

    fun fromJson(s: String): Pattern {
        val root = JSONObject(s)
        val patch = patchFromJson(root.optJSONObject("patch"))
        val p = Pattern(root.optInt("bpm", 120).coerceIn(30, 300), root.optInt("bars", 4).coerceIn(1, 32), ArrayList(), patch)
        val ns = root.optJSONArray("notes")
        if (ns != null) for (i in 0 until ns.length()) {
            val a = ns.getJSONArray(i)
            p.notes.add(Note(a.getInt(0), a.getDouble(1), a.getDouble(2), a.optInt(3, 100)))
        }
        return p
    }
}
