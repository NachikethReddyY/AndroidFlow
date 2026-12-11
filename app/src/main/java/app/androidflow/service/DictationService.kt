package app.androidflow.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import app.androidflow.AppGraph
import app.androidflow.R
import app.androidflow.ui.MainActivity
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Holds the microphone while recording (Android 14+ requires a foreground service of type microphone). */
class DictationService : Service() {
    companion object {
        const val ACTION_START = "app.androidflow.action.START_RECORDING"
        const val ACTION_STOP = "app.androidflow.action.STOP_RECORDING"
        const val ACTION_CANCEL = "app.androidflow.action.CANCEL_RECORDING"
        const val CHANNEL_ID = "dictation"
        const val NOTIFICATION_ID = 1001
    }

    private var watcher: Job? = null
    private var lastText = ""

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, getString(R.string.svc_channel_name), NotificationManager.IMPORTANCE_LOW),
        )
        Dictation.pruneHistory()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> { Dictation.stop(); finish(); return START_NOT_STICKY }
            ACTION_CANCEL -> { Dictation.cancel(); finish(); return START_NOT_STICKY }
        }
        try {
            startForeground(NOTIFICATION_ID, notification(getString(R.string.svc_listening)), ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        } catch (t: Throwable) { // ForegroundServiceStartNotAllowedException, SecurityException
            Dictation.onServiceFailed("Android would not let AndroidFlow use the microphone here: ${t.message ?: t.javaClass.simpleName}")
            finish()
            return START_NOT_STICKY
        }
        Dictation.onServiceReady()
        watcher?.cancel()
        watcher = AppGraph.get().scope.launch {
            Dictation.state.collect { s ->
                if (s is SessionState.Recording) {
                    val max = RecordingLimit.maxSeconds(AppGraph.get().settings.settings.value.maxRecordingMinutes)
                    val left = RecordingLimit.countdown(max, s.seconds)
                    val text = if (left != null) getString(R.string.svc_stopping_in, left) else getString(R.string.svc_listening)
                    if (text != lastText) {
                        lastText = text
                        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification(text))
                    }
                } else finish()
            }
        }
        return START_NOT_STICKY
    }

    private fun finish() {
        watcher?.cancel()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun notification(text: String): Notification {
        fun action(act: String, req: Int) = PendingIntent.getService(
            this, req, Intent(this, DictationService::class.java).setAction(act),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_mic)
            .setContentTitle(text)
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
            .addAction(Notification.Action.Builder(null, getString(R.string.svc_stop), action(ACTION_STOP, 1)).build())
            .addAction(Notification.Action.Builder(null, getString(R.string.svc_cancel), action(ACTION_CANCEL, 2)).build())
            .build()
    }

    override fun onDestroy() {
        watcher?.cancel()
        super.onDestroy()
    }
}
