package com.concerto.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager

/**
 * Runs while a recording is going. Its notification tells Android that Concerto is recording, which is what lets the
 * microphone keep working with the screen off or another app on top. It also keeps the processor awake so no audio is lost.
 * It does not touch the audio. The recording itself still lives in [Recorder].
 */
class RecordingService : Service() {
    private var lock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "Recording", NotificationManager.IMPORTANCE_LOW))
        }
        val open = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val b = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) Notification.Builder(this, CHANNEL) else @Suppress("DEPRECATION") Notification.Builder(this)
        val n = b.setContentTitle("Concerto is recording")
            .setContentText("Tap to go back and stop the recording")
            .setSmallIcon(R.drawable.ic_mic)
            .setContentIntent(open)
            .setOngoing(true)
            .build()
        // The microphone service type exists from Android 11. Older versions take the plain call.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) startForeground(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        else startForeground(ID, n)
        if (lock == null) {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            // Six hours at the most, so a forgotten recording cannot keep the phone awake for ever.
            lock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Concerto:recording").apply { acquire(6L * 60 * 60 * 1000) }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        try { lock?.let { if (it.isHeld) it.release() } } catch (e: Exception) { }
        lock = null
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL = "recording"
        private const val ID = 4107

        /** Starts the service. Returns false when Android would not allow it, and the recording then stops with the screen as before. */
        fun start(ctx: Context): Boolean = try {
            val i = Intent(ctx, RecordingService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) ctx.startForegroundService(i) else ctx.startService(i)
            true
        } catch (e: Exception) {
            false
        }

        fun stop(ctx: Context) {
            try { ctx.stopService(Intent(ctx, RecordingService::class.java)) } catch (e: Exception) { }
        }
    }
}
