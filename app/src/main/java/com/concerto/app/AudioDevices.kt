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
        val base = if (n.isBlank() || n.equals(android.os.Build.MODEL, true) || n.equals(t, true)) t else "$n ($t)"
        // A Bluetooth microphone is made for calls, so say so where people choose a recording device.
        return if (d.isSource && isBluetoothMic(d)) "$base, thin sound for music" else base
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

    /** True for a Bluetooth headset or earbud. Their microphones are made for calls, so the sound is thin. */
    fun isBluetoothMic(d: AudioDeviceInfo?): Boolean = d != null && (
        d.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
            (android.os.Build.VERSION.SDK_INT >= 31 && d.type == AudioDeviceInfo.TYPE_BLE_HEADSET)
        )

    /** The most channels this device can record at once, or 0 when Android does not say. */
    fun maxChannels(d: AudioDeviceInfo?): Int = d?.channelCounts?.maxOrNull() ?: 0

    /** The rate the phone's own audio hardware runs at, limited to the rates the engine offers. 48 kHz is the common one. */
    fun nativeEngineRate(c: Context): Int {
        val n = try { am(c).getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE)?.toIntOrNull() } catch (e: Exception) { null }
        return if (n != null && n in ENGINE_RATES) n else 48000
    }

    fun outLabel(): String = out?.let { label(it) } ?: "System default"
    fun inLabel(): String = inp?.let { label(it) } ?: "System default"
}
