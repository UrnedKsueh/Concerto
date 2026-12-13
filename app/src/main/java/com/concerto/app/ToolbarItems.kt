package com.concerto.app

/** One toolbar button or group that can be shown or hidden in Preferences. */
class ToolbarItem(val key: String, val label: String, val icon: Int, val shownIn: (Int) -> Boolean)

object ToolbarItems {
    // Workspace: 0 Simple, 1 Full, 2 Studio. Until the user changes an item, it follows the workspace.
    val ALL = listOf(
        ToolbarItem("play", "Play/Pause", R.drawable.ic_play) { true },
        ToolbarItem("stop", "Stop", R.drawable.ic_stop) { true },
        ToolbarItem("record", "Record", 0) { true },
        ToolbarItem("rewind", "Rewind to start", R.drawable.ic_back) { true },
        ToolbarItem("end", "Rewind to end", R.drawable.ic_fwd) { true },
        ToolbarItem("loop", "Toggle loop region", R.drawable.ic_loop) { true },
        ToolbarItem("pan", "Pan only, lock editing", R.drawable.ic_hand) { true },
        ToolbarItem("gain", "Clip gain", R.drawable.ic_gain) { it == 0 },
        ToolbarItem("split", "Split tool", R.drawable.ic_split) { it != 2 },
        ToolbarItem("spectral", "Toggle spectral view", R.drawable.ic_spectral) { it == 0 },
        ToolbarItem("zin", "Zoom in", R.drawable.ic_zi) { true },
        ToolbarItem("zout", "Zoom out", R.drawable.ic_zo) { true },
        ToolbarItem("zsel", "Zoom to selection", R.drawable.ic_zsel) { it == 1 },
        ToolbarItem("fit", "Zoom to fit project", R.drawable.ic_zfit) { it != 0 },
        ToolbarItem("ztog", "Zoom toggle", R.drawable.ic_ztog) { it == 1 },
        ToolbarItem("cut", "Cut", R.drawable.ic_cut) { it == 1 },
        ToolbarItem("copy", "Copy", R.drawable.ic_copy) { it == 1 },
        ToolbarItem("paste", "Paste", R.drawable.ic_paste) { it == 1 },
        ToolbarItem("trim", "Trim", R.drawable.ic_trim) { it != 0 },
        ToolbarItem("silence", "Silence", R.drawable.ic_silence) { it != 0 },
        ToolbarItem("timecode", "Timecode", R.drawable.ic_clock) { true },
        ToolbarItem("tempo", "Tempo", R.drawable.ic_metronome) { it == 2 },
        ToolbarItem("timesig", "Time signature", R.drawable.ic_timesig) { it == 2 },
        ToolbarItem("snap", "Snapping", R.drawable.ic_grid) { true },
        ToolbarItem("reclevel", "Record level", R.drawable.ic_mic) { true },
        ToolbarItem("playback", "Playback level", R.drawable.ic_speaker) { it != 0 }
    )

    fun all() = ALL

    fun visible(prefs: Prefs, key: String, ws: Int): Boolean {
        prefs.toolbarOverride(key)?.let { return it }
        return ALL.firstOrNull { it.key == key }?.shownIn?.invoke(ws) ?: true
    }
}
