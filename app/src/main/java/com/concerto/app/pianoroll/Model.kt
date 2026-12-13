package com.concerto.app.pianoroll

object C {
    val BG = 0xFF14181D.toInt()
    val PANEL = 0xFF1B2026.toInt()
    val PANEL2 = 0xFF262D35.toInt()
    val LANE = 0xFF171B22.toInt()
    val LINE = 0xFF2B3440.toInt()
    val TEXT = 0xFFE8ECF4.toInt()
    val DIM = 0xFF8A93A6.toInt()
    val BLUE = 0xFF5B8CFF.toInt()
    val ACC = BLUE
    val GO = 0xFF5BD13A.toInt()
    val REC = 0xFFFF4D6A.toInt()
    val AMBER = 0xFFF2B84B.toInt()
    // Module colors.
    val HEADER = 0xFF8493A8.toInt()
    val HEADER_TXT = 0xFF10151C.toInt()
    val KNOBBG = 0xFF9AA7BA.toInt()
    val KNOB_TXT = 0xFF1A2230.toInt()
    val DARKMOD = 0xFF14181D.toInt()
    // Kept names used by the parameter bars.
    val OSC = AMBER
    val FILT = BLUE
    val ENV = BLUE
    val LFO = BLUE
    val MOD = BLUE
    val FX = BLUE
}

const val SR = 44100

/** pitch is a MIDI note number (60 is C4). start and len are in beats. */
class Note(var pitch: Int, var start: Double, var len: Double, var vel: Int = 100)

/**
 * One wavetable oscillator. table picks the wavetable, pos (0 to 1) is where in the table it plays,
 * warp is a phase or waveshaping effect (Patch.WARPS) with warpAmt (0 to 1) as its amount.
 */
class Osc(
    var on: Boolean = true,
    var table: Int = 0,
    var pos: Float = 2f / 3f,
    var warp: Int = 0,
    var warpAmt: Float = 0f,
    var level: Float = 1f,
    var oct: Int = 0,
    var semi: Int = 0,
    var fine: Float = 0f,       // cents
    var voices: Int = 3,        // unison voices, 1 to 7
    var detune: Float = 12f,    // cents between the outer unison voices
    var width: Float = 0.7f,    // stereo spread of the unison voices
    var pan: Float = 0f         // -1 left to 1 right
)

/** Times are in seconds. */
class Env(var a: Float, var d: Float, var s: Float, var r: Float) {
    fun set(a: Float, d: Float, s: Float, r: Float): Env { this.a = a; this.d = d; this.s = s; this.r = r; return this }
}

class Lfo(var shape: Int = 0, var rate: Float = 2f)

/** One row of the modulation matrix: src (Patch.SRC) times amt goes to dst (Patch.DST). amt runs from -1 to 1. */
class ModSlot(var src: Int = 0, var dst: Int = 0, var amt: Float = 0f) {
    fun set(src: Int, dst: Int, amt: Float) { this.src = src; this.dst = dst; this.amt = amt }
}

/** The whole sound: two wavetable oscillators, sub, noise, filter, two envelopes, two LFOs, a mod matrix and effects. */
class Patch {
    var name = "Init"
    val oscA = Osc()
    val oscB = Osc(on = false, level = 0.7f)
    var sub = 0f
    var noise = 0f

    val amp = Env(0.003f, 0.25f, 0f, 0.25f)    // Env 1, always shapes the volume
    val env2 = Env(0.003f, 0.25f, 0f, 0.25f)   // Env 2, a free modulation source

    var fType = 0                // Patch.FILTERS
    var cutoff = 1800f
    var res = 0.25f
    var drive = 0f
    var envAmt = 2.5f            // octaves Env 2 opens the filter by
    var keytrack = 0f            // 0 to 1, how much the cutoff follows the note

    val lfo1 = Lfo(0, 2f)
    val lfo2 = Lfo(1, 4f)
    val mods = Array(6) { ModSlot() }

    var chorus = 0f
    var delayMix = 0f
    var delayDiv = 1
    var delayFb = 0.4f
    var reverbMix = 0f
    var reverbSize = 0.5f
    var volume = 0.6f

    fun copy(): Patch = Store.patchFromJson(Store.patchToJson(this))

    companion object {
        val FILTERS = listOf("Low 12", "Low 24", "High 12", "Band", "Notch")
        val WARPS = listOf("None", "Sync", "Bend +", "Bend −", "PWM", "Mirror", "Fold", "Crush", "FM ← A", "AM ← A", "RM ← A")
        const val WARPS_A = 8   // Osc A has the first 8, Osc B also the three that use Osc A
        val LFO_SHAPES = listOf("Sine", "Triangle", "Saw", "Square", "Random")
        val SRC = listOf("None", "Env 2", "LFO 1", "LFO 2", "Velocity", "Key", "Env 1", "Random")
        val DST = listOf("None", "A Position", "B Position", "A Warp", "B Warp", "Cutoff", "Resonance", "Pitch", "Volume", "Detune", "Drive")
        val DELAY_DIVS = listOf("1/16" to 0.25, "1/8" to 0.5, "1/8 dotted" to 0.75, "1/4" to 1.0, "1/4 dotted" to 1.5, "1/2" to 2.0)

        private fun mk(name: String, f: Patch.() -> Unit): Patch {
            val p = Patch()
            p.name = name
            p.f()
            return p
        }

        private const val SAW = 2f / 3f
        private const val TRI = 1f / 3f

        val PRESETS: List<Patch> = listOf(
            mk("Pluck") {
                oscA.pos = SAW
                amp.set(0.003f, 0.25f, 0f, 0.25f); env2.set(0.003f, 0.25f, 0f, 0.25f)
                cutoff = 1800f; res = 0.25f; envAmt = 2.5f; volume = 0.6f
            },
            mk("Warm pad") {
                oscA.pos = SAW; oscA.voices = 5; oscA.detune = 18f; oscA.width = 0.9f
                sub = 0.2f
                amp.set(0.6f, 0.5f, 0.8f, 1.2f); env2.set(0.6f, 0.5f, 0.8f, 1.2f)
                cutoff = 1200f; res = 0.1f; envAmt = 1f; volume = 0.5f
                chorus = 0.4f; reverbMix = 0.3f; reverbSize = 0.7f
            },
            mk("Sub bass") {
                oscA.pos = SAW; oscA.voices = 1; oscA.detune = 0f; oscA.width = 0f
                sub = 0.6f
                amp.set(0.005f, 0.15f, 0.7f, 0.1f); env2.set(0.005f, 0.15f, 0.7f, 0.1f)
                cutoff = 500f; res = 0.3f; envAmt = 1.5f; volume = 0.7f
            },
            mk("Lead") {
                oscA.pos = 1f; oscA.detune = 10f; oscA.width = 0.6f
                amp.set(0.01f, 0.1f, 0.8f, 0.2f); env2.set(0.01f, 0.1f, 0.8f, 0.2f)
                cutoff = 3500f; res = 0.2f; envAmt = 1.5f; volume = 0.45f
                delayMix = 0.2f; delayDiv = 2; delayFb = 0.35f
            },
            mk("Keys") {
                oscA.pos = TRI; oscA.voices = 2; oscA.detune = 6f; oscA.width = 0.5f
                amp.set(0.005f, 0.6f, 0.25f, 0.5f); env2.set(0.005f, 0.6f, 0.25f, 0.5f)
                cutoff = 5000f; res = 0f; envAmt = 0.5f; volume = 0.7f
            },
            mk("Glass pad") {
                oscA.table = 4; oscA.pos = 0.15f; oscA.voices = 4; oscA.detune = 14f; oscA.width = 0.9f
                lfo1.shape = 0; lfo1.rate = 0.25f
                mods[0].set(2, 1, 0.6f)
                amp.set(0.8f, 0.6f, 0.8f, 1.6f); env2.set(0.8f, 0.6f, 0.8f, 1.6f)
                cutoff = 9000f; res = 0.1f; envAmt = 0f; volume = 0.5f
                chorus = 0.3f; reverbMix = 0.45f; reverbSize = 0.8f
            },
            mk("Vowel lead") {
                oscA.table = 3; oscA.pos = 0.1f; oscA.voices = 2; oscA.detune = 8f; oscA.width = 0.5f
                lfo1.shape = 1; lfo1.rate = 0.7f
                mods[0].set(2, 1, 0.45f)
                amp.set(0.01f, 0.2f, 0.8f, 0.3f); env2.set(0.01f, 0.2f, 0.8f, 0.3f)
                cutoff = 7000f; res = 0.1f; envAmt = 0f; volume = 0.55f
                delayMix = 0.25f; delayDiv = 2; delayFb = 0.4f; reverbMix = 0.2f
            },
            mk("FM bell") {
                oscA.table = 5; oscA.pos = 0.1f; oscA.voices = 1; oscA.detune = 0f; oscA.width = 0f
                mods[0].set(1, 1, 0.7f)
                amp.set(0.001f, 1.4f, 0f, 1.4f); env2.set(0.001f, 1.1f, 0f, 1.1f)
                cutoff = 12000f; res = 0f; envAmt = 0f; volume = 0.55f
                reverbMix = 0.35f; reverbSize = 0.7f
            },
            mk("Wobble bass") {
                oscA.table = 2; oscA.pos = 0.8f; oscA.voices = 2; oscA.detune = 8f; oscA.width = 0.4f
                sub = 0.5f
                fType = 1; cutoff = 400f; res = 0.55f; envAmt = 0f; drive = 0.3f
                lfo1.shape = 1; lfo1.rate = 2f
                mods[0].set(2, 5, 0.35f)
                amp.set(0.003f, 0.2f, 0.8f, 0.15f); env2.set(0.003f, 0.2f, 0.8f, 0.15f)
                volume = 0.6f
            },
            mk("Fold bass") {
                oscA.table = 7; oscA.pos = 0.3f; oscA.voices = 1; oscA.detune = 0f; oscA.width = 0f
                sub = 0.4f
                mods[0].set(1, 1, 0.6f)
                amp.set(0.003f, 0.3f, 0.7f, 0.15f); env2.set(0.003f, 0.4f, 0.2f, 0.2f)
                cutoff = 2500f; res = 0.2f; envAmt = 0f; volume = 0.6f
            },
            mk("Organ") {
                oscA.table = 6; oscA.pos = 0.6f; oscA.voices = 1; oscA.detune = 0f; oscA.width = 0f
                amp.set(0.005f, 0.05f, 0.9f, 0.08f); env2.set(0.005f, 0.05f, 0.9f, 0.08f)
                cutoff = 8000f; res = 0f; envAmt = 0f; volume = 0.55f
                chorus = 0.5f
            },
            mk("PWM strings") {
                oscA.table = 1; oscA.pos = 0.2f; oscA.voices = 5; oscA.detune = 15f; oscA.width = 0.9f
                lfo1.shape = 0; lfo1.rate = 0.4f
                mods[0].set(2, 1, 0.4f)
                amp.set(0.35f, 0.4f, 0.8f, 0.9f); env2.set(0.35f, 0.4f, 0.8f, 0.9f)
                cutoff = 3500f; res = 0.1f; envAmt = 0.5f; volume = 0.5f
                chorus = 0.5f; reverbMix = 0.3f; reverbSize = 0.6f
            },
            mk("Detuned stack") {
                oscA.pos = SAW; oscA.voices = 7; oscA.detune = 25f; oscA.width = 1f; oscA.level = 0.8f
                oscB.on = true; oscB.pos = 1f; oscB.oct = -1; oscB.voices = 3; oscB.detune = 10f; oscB.level = 0.5f
                amp.set(0.01f, 0.3f, 0.7f, 0.4f); env2.set(0.01f, 0.4f, 0.2f, 0.4f)
                cutoff = 1500f; res = 0.2f; envAmt = 2f; volume = 0.45f
                reverbMix = 0.15f
            },
            mk("FM growl") {
                oscA.table = 0; oscA.pos = 0f; oscA.voices = 1; oscA.level = 0f
                oscB.on = true; oscB.table = 2; oscB.pos = 0.5f; oscB.warp = 8; oscB.warpAmt = 0.3f
                oscB.voices = 2; oscB.detune = 6f; oscB.level = 0.9f
                lfo1.shape = 1; lfo1.rate = 0.5f
                mods[0].set(2, 4, 0.4f)
                amp.set(0.005f, 0.2f, 0.8f, 0.2f); env2.set(0.005f, 0.2f, 0.8f, 0.2f)
                cutoff = 4000f; res = 0.2f; envAmt = 1f; volume = 0.5f
            }
        )
    }
}

class Pattern(
    var bpm: Int = 120,
    var bars: Int = 4,
    val notes: ArrayList<Note> = ArrayList(),
    var patch: Patch = Patch.PRESETS[0].copy()
) {
    val beatsPerBar = 4
    fun totalBeats(): Double = (bars * beatsPerBar).toDouble()

    /** Drops notes that start after the end and shortens ones that run past it. */
    fun fit() {
        val end = totalBeats()
        notes.removeAll { it.start >= end }
        for (n in notes) if (n.start + n.len > end) n.len = end - n.start
    }
}
