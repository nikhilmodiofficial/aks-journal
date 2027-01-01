package app.aks.journal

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

/**
 * Keeps AKS alive in the background while recording audio (microphone FGS) or converting long
 * saved voice notes into text (dataSync FGS), so Android never silences the mic or kills a
 * multi-hour offline transcription when the screen turns off.
 */
class RecordingService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START_RECORD -> recordingActive = true
            ACTION_STOP_RECORD -> recordingActive = false
            ACTION_START_TRANSCRIBE -> transcribingCount++
            ACTION_STOP_TRANSCRIBE -> transcribingCount = (transcribingCount - 1).coerceAtLeast(0)
            else -> recordingActive = true
        }
        if (!recordingActive && transcribingCount <= 0) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Recording & transcription", NotificationManager.IMPORTANCE_LOW).apply {
            description = "Shown while AKS is recording or transcribing on this phone"; setShowBadge(false)
        })
        val open = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val title = if (recordingActive) "AKS is recording" else "Turning voice note into text"
        val text = if (recordingActive) "Tap to return and save." else "Running privately on this phone."
        val notification = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_tile_mic).setContentTitle(title)
            .setContentText(text).setContentIntent(open).setOngoing(true)
            .setVisibility(Notification.VISIBILITY_PRIVATE).build()

        val fgsType = when {
            recordingActive && transcribingCount > 0 && Build.VERSION.SDK_INT >= 34 ->
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE or ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            recordingActive -> ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            else -> ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        }
        runCatching { startForeground(1, notification, fgsType) }.onFailure { stopSelf() }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        recordingActive = false
        transcribingCount = 0
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL = "recording"
        private const val ACTION_START_RECORD = "app.aks.journal.FGS_START_RECORD"
        private const val ACTION_STOP_RECORD = "app.aks.journal.FGS_STOP_RECORD"
        private const val ACTION_START_TRANSCRIBE = "app.aks.journal.FGS_START_TRANSCRIBE"
        private const val ACTION_STOP_TRANSCRIBE = "app.aks.journal.FGS_STOP_TRANSCRIBE"

        @Volatile private var recordingActive = false
        @Volatile private var transcribingCount = 0

        fun start(context: Context) {
            runCatching { context.startForegroundService(Intent(context, RecordingService::class.java).setAction(ACTION_START_RECORD)) }
        }
        fun stop(context: Context) {
            runCatching { context.startService(Intent(context, RecordingService::class.java).setAction(ACTION_STOP_RECORD)) }
        }
        fun startTranscribing(context: Context) {
            runCatching { context.startForegroundService(Intent(context, RecordingService::class.java).setAction(ACTION_START_TRANSCRIBE)) }
        }
        fun stopTranscribing(context: Context) {
            runCatching { context.startService(Intent(context, RecordingService::class.java).setAction(ACTION_STOP_TRANSCRIBE)) }
        }
    }
}
