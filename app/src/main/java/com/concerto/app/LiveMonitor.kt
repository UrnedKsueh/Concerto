package com.concerto.app

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.widget.Toast

/**
 * Input monitoring while not recording. It only runs with headphones connected,
 * because an open microphone through the speaker would howl.
 */
class LiveMonitor(private val act: Activity) {
    private val rec = Recorder().apply { keep = false; monitor = true }
    private var setup = ""
    private var asked = false
    private var told = false
    private var retryAt = 0L

    val active: Boolean get() = rec.active
    val peak: Float get() = rec.peak

    /** Call regularly while monitoring is wanted. Starts, restarts or stops as the devices and settings change. */
    fun update(prefs: Prefs, track: Track?) {
        if (act.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            stop()
            if (!asked) {
                asked = true
                act.requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQUEST)
            }
            return
        }
        if (!headphones()) {
            stop()
            if (!told) {
                told = true
                Toast.makeText(act, "Plug in headphones to hear input monitoring.", Toast.LENGTH_LONG).show()
            }
            return
        }
        told = false
        rec.gain = prefs.micGain / 100f
        rec.monitorFrom = track
        val source = MicInput.source(act, prefs.inputType)
        val channel = if (AudioDevices.maxChannels(AudioDevices.inp) > 2) prefs.inChannel else 0
        val now = "$source $channel ${prefs.recMono} ${AudioDevices.inp?.id} ${AudioDevices.out?.id}"
        if (rec.active && now != setup) stop()
        val time = android.os.SystemClock.elapsedRealtime()
        if (!rec.active && time >= retryAt) {
            rec.source = source
            rec.firstChannel = channel
            rec.stereo = !prefs.recMono
            setup = now
            // A microphone that will not open is tried again later, not five times a second.
            if (!rec.start()) retryAt = time + 3000
        }
    }

    fun stop() {
        if (rec.active) rec.stop()
    }

    private fun headphones(): Boolean {
        val chosen = AudioDevices.out
        if (chosen != null) return chosen.type in PRIVATE_OUTPUTS
        val am = act.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        return am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any { it.type in PRIVATE_OUTPUTS }
    }

    companion object {
        private const val REQUEST = 90
        private val PRIVATE_OUTPUTS = setOf(
            AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
            AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_USB_DEVICE,
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
            26 // Bluetooth LE headset, Android 12 and later
        )
    }
}
