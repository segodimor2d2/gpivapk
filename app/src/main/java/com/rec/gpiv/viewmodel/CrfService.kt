package com.rec.gpiv.viewmodel

import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.rec.gpiv.MainActivity
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal class CrfService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val notifications by lazy { getSystemService(NotificationManager::class.java) }
    private var work: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null

    companion object {
        private const val CHANNEL = "compression"
        private const val ACTIVE = 22
        private const val RESULT = 23
        private const val CANCEL = "com.rec.gpiv.CANCEL_CRF"
        private val current = MutableStateFlow<Int?>(null)
        val progress = current.asStateFlow()

        fun start(context: Context, source: Uri, folder: Uri, name: String, crf: Int) {
            if (!current.compareAndSet(null, 0)) return
            try {
                ContextCompat.startForegroundService(context, Intent(context, CrfService::class.java)
                    .putExtra("source", source.toString()).putExtra("folder", folder.toString())
                    .putExtra("name", name).putExtra("crf", crf))
            } catch (e: Exception) {
                current.value = null
                throw e
            }
        }

        fun cancel(context: Context) {
            if (current.value != null) context.startService(cancelIntent(context))
        }

        private fun cancelIntent(context: Context) =
            Intent(context, CrfService::class.java).setAction(CANCEL)
    }

    override fun onBind(intent: Intent?) = null

    private fun notification(title: String, text: String) =
        NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_upload)
            .setContentTitle(title).setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setOnlyAlertOnce(true).setSilent(true)
            .setContentIntent(PendingIntent.getActivity(this, 0,
                Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE))

    private fun running(name: String, crf: Int, percent: Int) =
        notification("Comprimindo vídeo · $percent%", "$name\nH.264 · CRF $crf · slow")
            .setOngoing(true).setProgress(100, percent, false)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .addAction(android.R.drawable.ic_delete, "Cancelar",
                PendingIntent.getService(this, ACTIVE, cancelIntent(this), PendingIntent.FLAG_IMMUTABLE))
            .build()

    override fun onStartCommand(intent: Intent, flags: Int, startId: Int): Int {
        if (intent.action == CANCEL) {
            work?.cancel() ?: stopSelf(startId)
            return START_NOT_STICKY
        }
        if (work != null) return START_NOT_STICKY
        val source = Uri.parse(requireNotNull(intent.getStringExtra("source")))
        val folder = Uri.parse(requireNotNull(intent.getStringExtra("folder")))
        val name = requireNotNull(intent.getStringExtra("name"))
        val crf = intent.getIntExtra("crf", -1)
        work = scope.launch(start = CoroutineStart.LAZY) {
            try {
                if (Build.VERSION.SDK_INT >= 26) {
                    notifications.createNotificationChannel(NotificationChannel(
                        CHANNEL, "Compressão de vídeos", NotificationManager.IMPORTANCE_LOW))
                }
                notifications.cancel(RESULT)
                val initial = running(name, crf, 0)
                when {
                    Build.VERSION.SDK_INT >= 35 -> startForeground(ACTIVE, initial, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING)
                    Build.VERSION.SDK_INT >= 29 -> startForeground(ACTIVE, initial, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
                    else -> startForeground(ACTIVE, initial)
                }
                wakeLock = getSystemService(PowerManager::class.java)
                    .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "gpiv:crf")
                wakeLock?.acquire(6 * 60 * 60 * 1000L)
                val result = ExportFiles(contentResolver, cacheDir).exportCrf(
                    source, folder, name, crf, applicationInfo.nativeLibraryDir
                ) { percent ->
                    launch {
                        if (percent > (current.value ?: 100)) {
                            current.value = percent
                            notifications.notify(ACTIVE, running(name, crf, percent))
                        }
                    }
                }
                report("Compressão concluída", "$name · CRF $crf\n$result")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.e("CrfService", "Erro na compressão", e)
                report("Falha na compressão", e.message ?: name)
            } finally {
                releaseWakeLock()
                stopForeground(STOP_FOREGROUND_REMOVE)
                work = null
                current.value = null
                stopSelf()
            }
        }
        work?.start()
        return START_NOT_STICKY
    }

    private fun report(title: String, text: String) {
        if (notifications.areNotificationsEnabled()) {
            notifications.notify(RESULT, notification(title, text).setAutoCancel(true).build())
        } else {
            Toast.makeText(this, "$title\n$text", Toast.LENGTH_LONG).show()
        }
    }

    private fun releaseWakeLock() {
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        work?.cancel()
        stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        releaseWakeLock()
        super.onDestroy()
    }
}
