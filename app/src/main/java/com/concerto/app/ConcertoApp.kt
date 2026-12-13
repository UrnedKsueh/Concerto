package com.concerto.app

import android.app.Application
import android.content.Context

/** Runs before any screen or audio object exists, so SR is already final when they are built. */
class ConcertoApp : Application() {
    override fun onCreate() {
        super.onCreate()
        val sp = getSharedPreferences("prefs", Context.MODE_PRIVATE)
        lockEngineRate(sp.getInt("sampleRate", 44100))
        AppFont.lock(sp.getString("fontFace", "Roboto") ?: "Roboto")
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
            old?.uncaughtException(t, e)
        }
    }
}
