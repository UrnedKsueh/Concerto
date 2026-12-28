package com.concerto.app

/**
 * Runs a track's live effects on the headphone signal while recording. It works on private copies,
 * so playback keeps its own effect memory and the recording itself stays dry.
 */
class MonitorFx {
    private var sources: List<RtEffect> = emptyList()
    private var clones: List<RtEffect> = emptyList()
    private var pos = 0L

    /** Processes interleaved stereo frames in place. Follows knob and on/off changes while recording. */
    fun process(track: Track?, buf: FloatArray, frames: Int) {
        if (track == null || !track.fxOn) {
            sources = emptyList()
            clones = emptyList()
            return
        }
        // The analyzer changes nothing you hear, so it is left out.
        val now = track.fx.filter { it.type != RtFx.ANALYZER }
        if (now.size != sources.size || now.indices.any { now[it] !== sources[it] }) {
            // Keep the copies that still match, so adding one effect does not cut off the others' tails.
            val old = sources.zip(clones)
            clones = now.map { s -> old.firstOrNull { it.first === s }?.second ?: s.copy() }
            sources = now
        }
        for (i in sources.indices) {
            val from = sources[i]
            val to = clones[i]
            to.enabled = from.enabled
            for (k in from.values.indices) {
                // Lookahead only adds delay between the microphone and your ears, so it is off here.
                val v = if (from.defs[k].key == "lookahead") 0f else from.values[k]
                if (to.values[k] != v) to.setAt(k, v)
            }
        }
        RtFx.run(clones, buf, frames, pos)
        pos += frames
    }
}
