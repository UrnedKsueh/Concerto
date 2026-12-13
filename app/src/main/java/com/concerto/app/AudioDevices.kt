package com.concerto.app

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager

/** The playback and recording devices on this phone, and the one the person picked (null is System default). */
object AudioDevices {
    @Volatile var out: AudioDeviceInfo? = null
    @Volatile var inp: AudioDeviceInfo? = null

    private fun am(c: Context) = c.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    private fun typeName(t: Int): String = when (t) {
        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> "Speaker"
        AudioDeviceInfo.TYPE_BUILTIN_EARPIECE -> "Earpiece"
        AudioDeviceInfo.TYPE_BUILTIN_MIC -> "Built-in microphone"
        AudioDeviceInfo.TYPE_WIRED_HEADSET -> "Wired headset"
        AudioDeviceInfo.TYPE_WIRED_HEADPHONES -> "Wired headphones"
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> "Bluetooth"
        AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> "Bluetooth headset"
        AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_ACCESSORY -> "USB audio"
        AudioDeviceInfo.TYPE_HDMI, AudioDeviceInfo.TYPE_HDMI_ARC -> "HDMI"
        AudioDeviceInfo.TYPE_LINE_ANALOG, AudioDeviceInfo.TYPE_LINE_DIGITAL -> "Line"
        AudioDeviceInfo.TYPE_DOCK -> "Dock"
        AudioDeviceInfo.TYPE_AUX_LINE -> "Aux line"
        else -> "Audio device"
    }

    fun label(d: AudioDeviceInfo): String {
        val n = d.productName?.toString().orEmpty()
        val t = typeName(d.type)
        return if (n.isBlank() || n.equals(android.os.Build.MODEL, true) || n.equals(t, true)) t else "$n ($t)"
    }

    private fun key(d: AudioDeviceInfo) = d.type.toString() + "|" + d.productName

    private val hidden = setOf(
        AudioDeviceInfo.TYPE_TELEPHONY, AudioDeviceInfo.TYPE_FM, AudioDeviceInfo.TYPE_FM_TUNER, AudioDeviceInfo.TYPE_TV_TUNER
    )

    /** Devices with one entry per label, in the order Android lists them. */
    fun outputs(c: Context): List<AudioDeviceInfo> =
        am(c).getDevices(AudioManager.GET_DEVICES_OUTPUTS).filter { it.type !in hidden }.distinctBy { label(it) }

    fun inputs(c: Context): List<AudioDeviceInfo> =
        am(c).getDevices(AudioManager.GET_DEVICES_INPUTS).filter { it.type !in hidden }.distinctBy { label(it) }

    fun isOut(d: AudioDeviceInfo) = out?.let { key(it) == key(d) } == true
    fun isIn(d: AudioDeviceInfo) = inp?.let { key(it) == key(d) } == true

    private fun ui(c: Context) = c.getSharedPreferences("ui", Context.MODE_PRIVATE)

    fun selectOut(c: Context, d: AudioDeviceInfo?) {
        out = d
        ui(c).edit().apply { if (d == null) remove("outDev") else putString("outDev", key(d)) }.apply()
    }

    fun selectIn(c: Context, d: AudioDeviceInfo?) {
        inp = d
        ui(c).edit().apply { if (d == null) remove("inDev") else putString("inDev", key(d)) }.apply()
    }

    /** Looks the saved choices up again. A device that is gone (unplugged) goes back to System default. */
    fun load(c: Context) {
        val o = ui(c).getString("outDev", null)
        val i = ui(c).getString("inDev", null)
        out = if (o == null) null else outputs(c).firstOrNull { key(it) == o }
        inp = if (i == null) null else inputs(c).firstOrNull { key(it) == i }
    }

    /** Returns how many playback and recording devices were found. */
    fun rescan(c: Context): Pair<Int, Int> {
        load(c)
        return outputs(c).size to inputs(c).size
    }

    fun outLabel(): String = out?.let { label(it) } ?: "System default"
    fun inLabel(): String = inp?.let { label(it) } ?: "System default"
}
