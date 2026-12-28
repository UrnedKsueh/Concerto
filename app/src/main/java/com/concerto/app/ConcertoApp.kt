package com.concerto.app

import android.app.Application
import android.content.Context

/** Runs before any screen or audio object exists, so SR is already final when they are built. */
class ConcertoApp : Application() {
    override fun onCreate() {
        super.onCreate()
        if (java.io.File("/proc/self/cmdline").readText().trim('\u0000').endsWith(":crash")) return
        val sp = getSharedPreferences("prefs", Context.MODE_PRIVATE)
        // Crash reports stay on the device. The next start offers to send one, and nothing leaves without a tap.
        val old = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            try {
                if (sp.getBoolean("crashReports", true)) {
                    val v = try { packageManager.getPackageInfo(packageName, 0).versionName } catch (x: Exception) { "?" }
                    java.io.File(filesDir, "crash.txt").writeText(
                        "Concerto " + v + ", Android " + android.os.Build.VERSION.RELEASE + ", " + android.os.Build.MODEL + "\n\n" + android.util.Log.getStackTraceString(e)
                    )
                }
            } catch (x: Throwable) {
            }
            try {
                startActivity(
                    android.content.Intent(this, CrashActivity::class.java)
                        .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_CLEAR_TASK)
                        .putExtra("trace", android.util.Log.getStackTraceString(e).take(60000))
                )
                android.os.Process.killProcess(android.os.Process.myPid())
            } catch (x: Throwable) {
                old?.uncaughtException(t, e)
            }
        }
        // A new install starts at the rate the phone's audio hardware runs at (usually 48 kHz), which avoids a
        // conversion and keeps latency down. People who already use Concerto keep the rate they have.
        val fresh = !getSharedPreferences("ui", Context.MODE_PRIVATE).getBoolean("setupDone", false)
        if (!sp.contains("sampleRate") && fresh) sp.edit().putInt("sampleRate", AudioDevices.nativeEngineRate(this)).apply()
        lockEngineRate(sp.getInt("sampleRate", 44100))
        AppFont.lock(sp.getString("fontFace", "Roboto") ?: "Roboto")
    }
}
