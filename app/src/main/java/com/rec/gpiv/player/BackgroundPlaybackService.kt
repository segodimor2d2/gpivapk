package com.rec.gpiv.player

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.rec.gpiv.MainActivity
import com.rec.gpiv.R

class BackgroundPlaybackService : Service() {
    private var wakeLock: PowerManager.WakeLock? = null

    @SuppressLint("WakelockTimeout") // Playback controls the lifetime of this service and lock.
    override fun onCreate() {
        super.onCreate()
        startForeground(NOTIFICATION_ID, playbackNotification())
        wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "$packageName:playback")
            .apply { acquire() }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int) = START_NOT_STICKY

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        wakeLock?.release()
        super.onDestroy()
    }

    private fun playbackNotification(): Notification {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.playback_notification_channel),
                NotificationManager.IMPORTANCE_LOW
            )
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
        val openPlayer = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                action = Intent.ACTION_MAIN
                addCategory(Intent.CATEGORY_LAUNCHER)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED
            },
            PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(getString(R.string.playback_notification_text))
            .setContentIntent(openPlayer)
            .setCategory(NotificationCompat.CATEGORY_TRANSPORT)
            .setOngoing(true)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "playback"
        private const val NOTIFICATION_ID = 1

        // The player ViewModels call these methods on the main thread.
        private val owners = mutableSetOf<Any>()

        fun acquire(context: Context, owner: Any) {
            if (owner in owners) return
            if (owners.isEmpty()) {
                try {
                    ContextCompat.startForegroundService(
                        context, Intent(context, BackgroundPlaybackService::class.java)
                    )
                } catch (e: IllegalStateException) {
                    Log.w("BackgroundPlayback", "Playback service start deferred", e)
                    return
                }
            }
            owners.add(owner)
        }

        fun release(context: Context, owner: Any) {
            if (owners.remove(owner) && owners.isEmpty()) {
                context.stopService(Intent(context, BackgroundPlaybackService::class.java))
            }
        }
    }
}
