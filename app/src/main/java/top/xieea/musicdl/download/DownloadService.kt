package top.xieea.musicdl.download

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import top.xieea.musicdl.MainActivity
import top.xieea.musicdl.core.ServiceLocator
import top.xieea.musicdl.log.BilingualLog
import top.xieea.musicdl.log.LogEvent

/**
 * Foreground service that keeps the process alive while downloads are running.
 *
 * The service itself only owns the notification, the wake lock and its
 * lifecycle; all queue/streaming logic lives in [DownloadEngine], which starts
 * the service when work appears and asks it to stop when the queue drains.
 */
class DownloadService : Service() {

    private var wakeLock: PowerManager.WakeLock? = null
    private var channelReady = false
    @Volatile
    private var stopping = false
    private var notificationPermissionLogged = false

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val engine = serviceLocatorEngine()
        if (engine == null) {
            BilingualLog.w(
                LogEvent.DOWNLOAD_SERVICE_START_FAILED,
                "error" to "download engine is not available",
            )
            stopSelf()
            return START_NOT_STICKY
        }
        if (!startForegroundSafely(buildNotification(DownloadNotificationState.IDLE))) {
            stopSelf()
            return START_NOT_STICKY
        }
        acquireWakeLock()
        logNotificationPermissionIfNeeded()
        engine.onServiceStarted(this)
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        releaseWakeLock()
        serviceLocatorEngine()?.onServiceDestroyed(this)
        BilingualLog.i(LogEvent.DOWNLOAD_SERVICE_STOP)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    /** Called by the engine whenever the queue/progress changes. */
    fun updateNotification(state: DownloadNotificationState) {
        if (stopping) return
        runCatching {
            NotificationManagerCompat.from(this).notify(NOTIFICATION_ID, buildNotification(state))
        }
    }

    /** Called by the engine when the queue is empty. */
    fun requestStop() {
        if (stopping) return
        stopping = true
        Handler(Looper.getMainLooper()).post {
            runCatching { ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE) }
            stopSelf()
        }
    }

    // ----------------------------------------------------------- notification

    private fun ensureChannel() {
        if (channelReady) return
        runCatching {
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            if (manager.getNotificationChannel(CHANNEL_ID) == null) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    DownloadNotificationFormatter.channelName(),
                    NotificationManager.IMPORTANCE_LOW,
                ).apply {
                    description = DownloadNotificationFormatter.channelDescription()
                    setShowBadge(false)
                    setSound(null, null)
                    enableVibration(false)
                }
                manager.createNotificationChannel(channel)
            }
            channelReady = true
        }
    }

    private fun buildNotification(state: DownloadNotificationState): Notification {
        val contentIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            contentIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(DownloadNotificationFormatter.title(state.activeCount, state.runningTitle))
            .setContentText(
                DownloadNotificationFormatter.progressText(
                    state.activeCount,
                    state.percent,
                    state.queuedCount,
                ),
            )
            .setOnlyAlertOnce(true)
            .setContentIntent(pendingIntent)
            .setOngoing(state.activeCount > 0)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
        if (state.activeCount > 0) {
            val percent = state.percent
            if (percent != null) {
                builder.setProgress(100, percent, false)
            } else {
                builder.setProgress(0, 0, true)
            }
        } else {
            builder.setProgress(0, 0, false)
        }
        return builder.build()
    }

    private fun startForegroundSafely(notification: Notification): Boolean = runCatching {
        val foregroundType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        } else {
            0
        }
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, foregroundType)
    }.onFailure { error ->
        if (!startFailureLogged) {
            startFailureLogged = true
            BilingualLog.exception(
                LogEvent.DOWNLOAD_SERVICE_START_FAILED,
                error,
                "error" to (error.message ?: error.javaClass.simpleName),
            )
        }
    }.isSuccess

    private fun logNotificationPermissionIfNeeded() {
        if (notificationPermissionLogged) return
        if (Build.VERSION.SDK_INT < 33) return
        val granted = ContextCompat.checkSelfPermission(
            this,
            "android.permission.POST_NOTIFICATIONS",
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) {
            notificationPermissionLogged = true
            BilingualLog.w(LogEvent.NOTIFICATION_PERMISSION_DENIED)
        }
    }

    // --------------------------------------------------------------- wakelock

    @SuppressLint("WakelockTimeout")
    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        runCatching {
            val manager = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
            val lock = manager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, WAKE_LOCK_TAG)
            lock.setReferenceCounted(false)
            lock.acquire()
            wakeLock = lock
        }
    }

    private fun releaseWakeLock() {
        runCatching { wakeLock?.takeIf { it.isHeld }?.release() }
        wakeLock = null
    }

    private fun serviceLocatorEngine(): DownloadEngine? = runCatching {
        ServiceLocator.container().downloads as? DownloadEngine
    }.getOrNull()

    companion object {
        @Volatile
        private var startFailureLogged: Boolean = false

        private const val CHANNEL_ID: String = DownloadNotificationFormatter.CHANNEL_ID
        private const val NOTIFICATION_ID: Int = DownloadNotificationFormatter.NOTIFICATION_ID
        private const val WAKE_LOCK_TAG: String = "MusicDL:DownloadService"

        /** Starts (or reuses) the foreground service. Safe to call from the UI. */
        fun start(context: Context) {
            val intent = Intent(context, DownloadService::class.java)
            ContextCompat.startForegroundService(context, intent)
        }
    }
}
