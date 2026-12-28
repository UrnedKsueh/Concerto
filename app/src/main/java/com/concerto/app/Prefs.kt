package com.concerto.app

import android.content.Context
import android.content.SharedPreferences

/** All Preferences dialog values. Stored in one SharedPreferences file named "prefs". */
class Prefs(ctx: Context) {
    private val sp: SharedPreferences = ctx.getSharedPreferences("prefs", Context.MODE_PRIVATE)
    private val ui: SharedPreferences = ctx.getSharedPreferences("ui", Context.MODE_PRIVATE)

    private fun s(k: String, d: String) = sp.getString(k, d) ?: d
    private fun b(k: String, d: Boolean) = sp.getBoolean(k, d)
    private fun i(k: String, d: Int) = sp.getInt(k, d)

    private fun put(k: String, v: Any) {
        val e = sp.edit()
        when (v) {
            is String -> e.putString(k, v)
            is Boolean -> e.putBoolean(k, v)
            is Int -> e.putInt(k, v)
        }
        e.apply()
    }

    fun reset() {
        sp.edit().clear().apply()
    }

    /** A copy of every stored value, so Cancel can put them back. */
    fun snapshot(): Map<String, Any?> = HashMap(sp.all)

    fun restore(m: Map<String, Any?>) {
        val e = sp.edit().clear()
        for ((k, v) in m) when (v) {
            is String -> e.putString(k, v)
            is Boolean -> e.putBoolean(k, v)
            is Int -> e.putInt(k, v)
        }
        e.apply()
    }

    // General
    var updateCheck: Boolean get() = b("updateCheck", true); set(v) = put("updateCheck", v)
    var crashReports: Boolean get() = b("crashReports", true); set(v) = put("crashReports", v)
    var usageInfo: Boolean get() = b("usageInfo", true); set(v) = put("usageInfo", v)

    /** True once the Quick setup pages have been finished. Kept in the "ui" file so Reset preferences does not bring them back. */
    var setupDone: Boolean
        get() = ui.getBoolean("setupDone", false)
        set(v) { ui.edit().putBoolean("setupDone", v).apply() }

    /** The effects used lately, newest first, separated by "|". Shown at the top of the effect finder. */
    var recentEffects: String get() = s("recentFx", ""); set(v) = put("recentFx", v)
    /** What was picked in the Export window last time, so it comes back the same. 0 and -1 mean nothing was picked yet. */
    var exportRateChoice: Int get() = i("expRate", 0); set(v) = put("expRate", v)
    var exportNormalizeChoice: Boolean get() = b("expNorm", false); set(v) = put("expNorm", v)
    /** 1 dither was on, 0 it was off, -1 nothing picked yet. */
    var exportDitherChoice: Int get() = i("expDither", -1); set(v) = put("expDither", v)
    var exportMutedChoice: Boolean get() = b("expMuted", false); set(v) = put("expMuted", v)

    /** True once Concerto has asked (on Android 13 and newer) to show the recording notification, so it asks only once. */
    var askedNotifications: Boolean
        get() = ui.getBoolean("askedNotifications", false)
        set(v) { ui.edit().putBoolean("askedNotifications", v).apply() }

    /** The version code whose What's new page was last shown. Kept in the "ui" file like [setupDone]. 0 means never. */
    var whatsNewSeen: Int
        get() = ui.getInt("whatsNewSeen", 0)
        set(v) { ui.edit().putInt("whatsNewSeen", v).apply() }

    /** True once the first-use tour has been seen or skipped. Kept in the "ui" file like [setupDone]. */
    var tourDone: Boolean
        get() = ui.getBoolean("tourDone", false)
        set(v) { ui.edit().putBoolean("tourDone", v).apply() }

    // Appearance
    /** 0 Light, 1 Dark. */
    var theme: Int get() = i("theme", 1); set(v) = put("theme", v)
    /** True when the light theme should be used, taking "Follow system theme" into account. */
    fun isLight(ctx: Context): Boolean {
        if (followSystemTheme) {
            val night = ctx.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK
            return night != android.content.res.Configuration.UI_MODE_NIGHT_YES
        }
        return theme == 0
    }
    var followSystemTheme: Boolean get() = b("followTheme", false); set(v) = put("followTheme", v)
    /** Toolbar overrides written as "key=1,key=0". An item that is not listed follows the workspace. */
    var toolbarSet: String get() = s("toolbar", ""); set(v) = put("toolbar", v)
    fun toolbarOverride(key: String): Boolean? {
        for (part in toolbarSet.split(',')) {
            val kv = part.split('=')
            if (kv.size == 2 && kv[0] == key) return kv[1] == "1"
        }
        return null
    }
    fun setToolbar(key: String, on: Boolean) {
        val m = LinkedHashMap<String, String>()
        for (part in toolbarSet.split(',')) {
            val kv = part.split('=')
            if (kv.size == 2) m[kv[0]] = kv[1]
        }
        m[key] = if (on) "1" else "0"
        toolbarSet = m.entries.joinToString(",") { it.key + "=" + it.value }
    }
    var highContrast: Boolean get() = b("highContrast", false); set(v) = put("highContrast", v)
    /** The workspace: 0 Simple, 1 Full, 2 Studio. It changes the toolbar and, in Music, the ruler. */
    var workspace: Int get() = i("workspace", 0); set(v) = put("workspace", v)
    var accent: Int get() = i("accent", 5); set(v) = put("accent", v)
    /** True once an accent colour has been picked. Until then the app keeps its default blue. */
    val hasAccent: Boolean get() = sp.contains("accent")
    /** The accent colour the app should use now. */
    fun accentColor(): Int = if (hasAccent) ACCENTS[accent.coerceIn(0, ACCENTS.size - 1)] else C.ACC_DEFAULT
    var clipColorful: Boolean get() = b("clipColorful", true); set(v) = put("clipColorful", v)
    /** "Roboto" (the Android default), "Serif" or "Monospace". Applied when the app starts. */
    var fontFace: String get() = s("fontFace", "Roboto"); set(v) = put("fontFace", v)
    var bodyTextSize: Int get() = i("bodyTextSize", 12); set(v) = put("bodyTextSize", v)

    // Audio settings
    var sampleRate: Int get() = i("sampleRate", 44100); set(v) = put("sampleRate", v)
    var float32: Boolean get() = b("float32", true); set(v) = put("float32", v)
    var recMono: Boolean get() = b("recMono", true); set(v) = put("recMono", v)
    var bufferMs: Int get() = i("bufferMs", 100); set(v) = put("bufferMs", v)
    var latencyMs: Int get() = i("latencyMs", 0); set(v) = put("latencyMs", v)
    /** What the phone does to the microphone sound. 0 Raw, 1 Voice, 2 Standard. See [MicInput]. */
    var inputType: Int get() = i("inputType", MicInput.RAW); set(v) = put("inputType", v)
    /** When playback asks Android for its low latency path. 0 never, 1 only while recording, 2 always. */
    var lowLatency: Int get() = i("lowLatency", 1); set(v) = put("lowLatency", v)
    /** Keeps the screen on while recording, so the phone does not lock and the recording goes on. */
    var keepAwakeRec: Boolean get() = b("keepAwakeRec", true); set(v) = put("keepAwakeRec", v)
    /** Lets a recording go on when the screen turns off or another app is in front. A notification shows while it does. */
    var bgRecording: Boolean get() = b("bgRecording", true); set(v) = put("bgRecording", v)
    /** The first input of a multichannel interface to record from, counted from 1. 0 means the interface's default inputs. */
    var inChannel: Int get() = i("inChannel", 0); set(v) = put("inChannel", v)
    var meterDb: Int get() = i("meterDb", 60); set(v) = put("meterDb", v)

    // Audio editing
    var applyAllWhenNoSel: Boolean get() = b("applyAll", true); set(v) = put("applyAll", v)
    var closeGapOnDelete: Boolean get() = b("closeGap", false); set(v) = put("closeGap", v)
    var pastePushes: Boolean get() = b("pastePush", false); set(v) = put("pastePush", v)
    var alwaysMono: Boolean get() = b("alwaysMono", false); set(v) = put("alwaysMono", v)
    var asymStereo: Boolean get() = b("asymStereo", false); set(v) = put("asymStereo", v)

    // Playback / Recording
    var quality: Int get() = i("quality", 3); set(v) = put("quality", v)
    var dither: Int get() = i("dither", 0); set(v) = put("dither", v)
    var shortSkip: Int get() = i("shortSkip", 5); set(v) = put("shortSkip", v)
    var longSkip: Int get() = i("longSkip", 15); set(v) = put("longSkip", v)
    var inputMonitor: Boolean get() = b("inputMonitor", false); set(v) = put("inputMonitor", v)
    var micMeter: Boolean get() = b("micMeter", true); set(v) = put("micMeter", v)
    var leadInSec: Int get() = i("leadIn", 0); set(v) = put("leadIn", v)
    var crossfadeMs: Int get() = i("crossfade", 10); set(v) = put("crossfade", v)

    // Toolbar: clock format (index into TimeFmt.NAMES) and the microphone level popup (0 to 100)
    var timeFormat: Int get() = i("timeFormat", TimeFmt.DEFAULT); set(v) = put("timeFormat", v)
    var micGain: Int get() = i("micGain", 100); set(v) = put("micGain", v)

    // Spectral display
    var showClipping: Boolean get() = b("showClipping", false); set(v) = put("showClipping", v)
    var startupAnimation: Boolean get() = b("startupAnimation", true); set(v) = put("startupAnimation", v)
    var showRms: Boolean get() = b("showRms", false); set(v) = put("showRms", v)
    /** The two zoom states the zoom toggle button switches between. */
    var zoomState1: String get() = s("zoomState1", "Zoom Default"); set(v) = put("zoomState1", v)
    var zoomState2: String get() = s("zoomState2", "Fit project"); set(v) = put("zoomState2", v)
    /** Custom workspaces made with Create new workspace, one per line as name|base (0 Simple, 1 Full, 2 Studio). */
    var customWorkspaces: String get() = s("customWs", ""); set(v) = put("customWs", v)
    /** The name of the custom workspace in use, or empty for a built-in one. */
    /** The toolbar overrides kept for each workspace, by workspace name. */
    fun wsToolbar(id: String): String = s("wsTb_" + id, "")
    fun setWsToolbar(id: String, v: String) = put("wsTb_" + id, v)
    var customWsName: String get() = s("customWsName", ""); set(v) = put("customWsName", v)
    var spectralSel: Boolean get() = b("spectralSel", true); set(v) = put("spectralSel", v)
    var specScale: String get() = s("specScale", "Mel"); set(v) = put("specScale", v)
    var specMaxHz: Int get() = i("specMax", 20000); set(v) = put("specMax", v)
    var specMinHz: Int get() = i("specMin", 0); set(v) = put("specMin", v)
    var specGain: Int get() = i("specGain", 20); set(v) = put("specGain", v)
    var specRange: Int get() = i("specRange", 80); set(v) = put("specRange", v)
    var specBoost: Int get() = i("specBoost", 0); set(v) = put("specBoost", v)
    var specScheme: String get() = s("specScheme", "Ember"); set(v) = put("specScheme", v)
    var specAlgo: String get() = s("specAlgo", "Frequencies"); set(v) = put("specAlgo", v)
    var specWindow: String get() = s("specWindow", "2048"); set(v) = put("specWindow", v)
    var specWinType: String get() = s("specWinType", "Hann"); set(v) = put("specWinType", v)
    var specPad: String get() = s("specPad", "2"); set(v) = put("specPad", v)

    // Music
    /** 0 Always, 1 Depending on workspace, 2 Never. */
    var detectTempo: Int get() = i("detectTempo", 1); set(v) = put("detectTempo", v)
    var tempoFull: Boolean get() = b("tempoFull", false); set(v) = put("tempoFull", v)
    var tempoStudio: Boolean get() = b("tempoStudio", true); set(v) = put("tempoStudio", v)
    var tempoSimple: Boolean get() = b("tempoSimple", false); set(v) = put("tempoSimple", v)
    var askMusicEachTime: Boolean get() = b("askMusic", true); set(v) = put("askMusic", v)

    // Export
    var showExportDialog: Boolean get() = b("showExportDialog", true); set(v) = put("showExportDialog", v)
    /** 0 Always ask, 1 Always save to cloud, 2 Always save to computer. */
    var saveBehavior: Int get() = i("saveBehavior", 0); set(v) = put("saveBehavior", v)
    var exportFloat: Boolean get() = b("exportFloat", false); set(v) = put("exportFloat", v)
    /** Default WAV format: 0 16-bit PCM, 1 24-bit PCM, 2 32-bit float. Starts from the older exportFloat choice. */
    var exportBits: Int
        get() = if (sp.contains("exportBits")) i("exportBits", 0).coerceIn(0, 2) else if (exportFloat) 2 else 0
        set(v) { put("exportBits", v); put("exportFloat", v == 2) }
    /** Sample format a new track starts with (index into TrackOpts.FORMAT_NAMES). */
    var defaultFormat: Int get() = i("defaultFormat", TrackOpts.FORMAT_FLOAT).coerceIn(0, 2); set(v) = put("defaultFormat", v)

    // Plugins
    /** 0 Group effects, 1 Display effects in one flat list. Read by the Add effect menu. */
    var effectMenuFlat: Int get() = i("effectMenuFlat", 0); set(v) = put("effectMenuFlat", v)

    companion object {
        val ACCENTS = intArrayOf(
            0xFFEF5350.toInt(), 0xFFE67E00.toInt(), 0xFFB8961C.toInt(), 0xFF2EAA4A.toInt(),
            0xFF2196F3.toInt(), 0xFF9166FF.toInt(), 0xFFE04FC0.toInt()
        )
    }
}
