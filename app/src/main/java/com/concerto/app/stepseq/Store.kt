package com.concerto.app.stepseq

import org.json.JSONArray
import org.json.JSONObject

object Store {
    fun toJson(p: Pattern): String {
        val chs = JSONArray()
        for (ch in p.channels) {
            val ns = JSONArray()
            for (n in ch.notes) ns.put(JSONArray().put(n.pitch).put(n.step).put(n.len).put(n.vel))
            chs.put(
                JSONObject().put("name", ch.name).put("kind", ch.kind)
                    .put("vol", ch.vol.toDouble()).put("pan", ch.pan.toDouble())
                    .put("mute", ch.mute).put("notes", ns).put("uri", ch.uri ?: "")
            )
        }
        return JSONObject().put("bpm", p.bpm).put("bars", p.bars).put("channels", chs).toString()
    }

    fun fromJson(s: String): Pattern {
        val root = JSONObject(s)
        val list = ArrayList<Channel>()
        val chs = root.optJSONArray("channels")
        if (chs != null) for (i in 0 until chs.length()) {
            val o = chs.getJSONObject(i)
            val kind = o.optInt("kind", 0)
            if (kind !in 0..SAMPLE) continue
            val uri = o.optString("uri", "").ifEmpty { null }
            if (kind == SAMPLE && uri == null) continue
            val ch = Channel(
                o.optString("name", "Channel"),
                kind,
                o.optDouble("vol", 0.8).toFloat().coerceIn(0f, 1f),
                o.optDouble("pan", 0.0).toFloat().coerceIn(-1f, 1f),
                o.optBoolean("mute", false),
                ArrayList(),
                if (kind == SAMPLE) uri else null
            )
            val ns = o.optJSONArray("notes")
            if (ns != null) for (k in 0 until ns.length()) {
                val a = ns.getJSONArray(k)
                ch.notes.add(Note(a.getInt(0), a.getDouble(1), a.getDouble(2), a.optInt(3, 100)))
            }
            list.add(ch)
        }
        if (list.isEmpty()) list.addAll(Pattern.defaultChannels())
        val p = Pattern(root.optInt("bpm", 130).coerceIn(30, 300), root.optInt("bars", 1).coerceIn(1, MAX_BARS), list)
        p.fit()
        return p
    }
}
