package app.androidflow.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.core.app.NotificationCompat
import app.androidflow.AppGraph
import app.androidflow.R
import app.androidflow.core.ModelCatalog
import app.androidflow.engine.ModelState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Keeps the process alive and shows progress while ModelManager downloads. The downloading itself
 * runs in ModelManager; this service only watches its states and stops when nothing is left.
 */
class DownloadService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var watcher: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ensureChannel()
        startForeground(NOTIFICATION_ID, build("Downloading models", 0, indeterminate = true), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        val models = AppGraph.get().models
        if (intent?.action == ACTION_CANCEL) models.cancelAll()
        if (watcher == null) {
            watcher = scope.launch {
                var sawActive = false
                models.states.collect { states ->
                    val active = states.filter { it.value is ModelState.Downloading || it.value is ModelState.Verifying }
                    if (active.isEmpty()) {
                        finish(states, sawActive)
                        return@collect
                    }
                    sawActive = true
                    var done = 0L
                    var total = 0L
                    var verifying = false
                    for ((_, s) in active) when (s) {
                        is ModelState.Downloading -> { done += s.bytesDone; total += s.bytesTotal }
                        is ModelState.Verifying -> verifying = true
                        else -> Unit
                    }
                    val percent = if (total > 0) (done * 100 / total).toInt().coerceIn(0, 100) else 0
                    val title = if (active.size == 1) "Downloading ${ModelCatalog.byId(active.keys.first())?.name ?: "model"}" else "Downloading ${active.size} models"
                    val notif = if (verifying && total == 0L) build("Checking downloaded files", 0, indeterminate = true)
                    else build(title, percent, indeterminate = false)
                    getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notif)
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun finish(states: Map<String, ModelState>, sawActive: Boolean) {
        if (sawActive) {
            val failed = states.values.filterIsInstance<ModelState.Failed>().firstOrNull()
            val text = failed?.message ?: "Models are ready."
            val done = NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_mic)
                .setContentTitle(if (failed != null) "Download failed" else "Download complete")
                .setContentText(text)
                .setAutoCancel(true)
                .build()
            getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID + 1, done)
        }
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun build(title: String, percent: Int, indeterminate: Boolean): Notification {
        val cancel = PendingIntent.getService(
            this, 0, Intent(this, DownloadService::class.java).setAction(ACTION_CANCEL),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_mic)
            .setContentTitle(title)
            .setContentText(if (indeterminate) null else "$percent%")
            .setProgress(100, percent, indeterminate)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .addAction(0, "Cancel", cancel)
            .build()
    }

    private fun ensureChannel() {
        val nm = getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL_ID, "Model downloads", NotificationManager.IMPORTANCE_LOW))
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        const val ACTION_START = "app.androidflow.action.START_DOWNLOAD"
        const val ACTION_CANCEL = "app.androidflow.action.CANCEL_DOWNLOAD"
        private const val CHANNEL_ID = "downloads"
        private const val NOTIFICATION_ID = 4101
    }
}
