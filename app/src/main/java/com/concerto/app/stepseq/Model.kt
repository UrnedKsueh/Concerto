package com.concerto.app.stepseq

object C {
    val BG = 0xFF12151B.toInt()
    val TEXT = 0xFFE8ECF4.toInt()
    val DIM = 0xFF9AA0B0.toInt()
    val ACC = 0xFFFF7A3C.toInt()
    val ACCDARK = 0xFF2A1A12.toInt()
    val BTN = 0xFF2C323E.toInt()
    val BTNPRESS = 0xFF3A4252.toInt()
    val RACKBG = 0xFF1E222B.toInt()
    val PANEL = 0xFF1B1F27.toInt()
    val FIELD = 0xFF12151B.toInt()
    val EDGE = 0xFF2A2F3A.toInt()
    val RULER = 0xFF181B22.toInt()
    val ROWA = 0xFF232833.toInt()
    val ROWB = 0xFF272C38.toInt()
    val ROWSEL = 0xFF30384A.toInt()
    val ROWLINE = 0xFF1A1D24.toInt()
    val BARSHADE = 0x12FFFFFF
    val BARLINE = 0xFF566074.toInt()
    val BEATLINE = 0xFF3C4455.toInt()
    val STEPLINE = 0xFF2F3541.toInt()
    val CLIP = 0xFF2CF5A0.toInt()
    val HEAD = 0xFF3FD0E0.toInt()
    val MUTED = 0xFF7C8394.toInt()
    val LEDON = 0xFF8CFF7A.toInt()
    val LEDOFF = 0xFF2F4A2D.toInt()
    val KNOB = 0xFF1A1D24.toInt()
    val KNOBEDGE = 0xFF7C8394.toInt()
    val NUMBOX = 0xFF2C323E.toInt()
    val NAMEBTN = 0xFF3B4352.toInt()
    val NAMESEL = 0xFF52607A.toInt()
    val METER = 0xFF3A4150.toInt()
    val SBTRACK = 0xFF2A2F3A.toInt()
    val SBTHUMB = 0xFF5B657A.toInt()
    val KIND = intArrayOf(
        0xFFFF7A3C.toInt(),
        0xFFFFC23C.toInt(),
        0xFF5BD6FF.toInt(),
        0xFFB57BFF.toInt(),
        0xFFFF6FA5.toInt()
    )
}

const val SR = 44100
const val ROOT = 60
const val STEPS_PER_BAR = 16
const val MAX_BARS = 64
const val KICK = 0
const val CLAP = 1
const val HAT = 2
const val SNARE = 3
const val SAMPLE = 4

val KIND_NAMES = listOf("808 Kick", "808 Clap", "808 HiHat", "808 Snare")

class Note(var pitch: Int, var step: Double, var len: Double, var vel: Int = 100)

class Channel(
    var name: String,
    val kind: Int,
    var vol: Float = 0.8f,
    var pan: Float = 0f,
    var mute: Boolean = false,
    val notes: ArrayList<Note> = ArrayList(),
    val uri: String? = null
) {
    fun copy(): Channel = Channel(name, kind, vol, pan, mute, ArrayList(notes.map { Note(it.pitch, it.step, it.len, it.vel) }), uri)
}

class Pattern(
    var bpm: Int = 130,
    var bars: Int = 1,
    val channels: ArrayList<Channel> = defaultChannels()
) {
    fun totalSteps(): Int = bars * STEPS_PER_BAR

    fun fit() {
        val end = totalSteps().toDouble()
        for (ch in channels) {
            ch.notes.removeAll { it.step >= end }
            for (n in ch.notes) if (n.step + n.len > end) n.len = end - n.step
        }
    }

    companion object {
        fun defaultChannels(): ArrayList<Channel> = arrayListOf(
            Channel("808 Kick", KICK),
            Channel("808 Clap", CLAP),
            Channel("808 HiHat", HAT, 0.6f),
            Channel("808 Snare", SNARE)
        )
    }
}
