package io.github.kwensiu.dpis.diagnostics.device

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
import io.github.kwensiu.dpis.MainActivity
import io.github.kwensiu.dpis.diagnostics.Coordinator.Host.ForegroundServiceStartResult
import io.github.kwensiu.dpis.diagnostics.DiagnosticForegroundPolicy
import io.github.kwensiu.dpis.runtime.ConfigStoreFactory
import io.github.kwensiu.dpis.R
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentLinkedQueue

/** Keeps the diagnostic process foreground without owning collection or timer logic. */
class DiagnosticForegroundService : Service() {
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onCreate() {
        super.onCreate()
        ensureNotificationChannel(this)
        recordLifecycleEvent("diagnostic foreground service onCreate")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val notification = try {
            buildCollectingNotification(intent)
        } catch (throwable: Throwable) {
            recordLifecycleEvent(
                "diagnostic foreground service notification creation failed: " +
                    (throwable.message ?: throwable::class.java.simpleName),
            )
            stopSelf(startId)
            return START_NOT_STICKY
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        } catch (throwable: Throwable) {
            recordForegroundEntryFailure(throwable)
            stopSelf(startId)
            return START_NOT_STICKY
        }
        recordLifecycleEvent("diagnostic foreground service entered foreground")
        acquireWakeLock()
        return START_NOT_STICKY
    }

    private fun recordForegroundEntryFailure(throwable: Throwable) {
        recordLifecycleEvent(
            "diagnostic foreground service foreground entry failed: " +
                (throwable.message ?: throwable::class.java.simpleName),
        )
    }



    override fun onDestroy() {
        releaseWakeLock()
        recordLifecycleEvent("diagnostic foreground service onDestroy")
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun acquireWakeLock() {
        try {
            val manager = getSystemService(PowerManager::class.java)
            val existing = wakeLock
            if (existing?.isHeld == true) return
            wakeLock = manager.newWakeLock(
                PowerManager.PARTIAL_WAKE_LOCK,
                "dpis:diagnostic-capture",
            ).apply {
                setReferenceCounted(false)
                acquire(WAKE_LOCK_TIMEOUT_MS)
            }
            recordLifecycleEvent("wake lock acquired")
        } catch (throwable: Throwable) {
            recordLifecycleEvent(
                "wake lock acquire failed: " +
                    (throwable.message ?: throwable::class.java.simpleName),
            )
        }
    }

    private fun releaseWakeLock() {
        val lock = wakeLock ?: return
        wakeLock = null
        try {
            if (lock.isHeld) {
                lock.release()
                recordLifecycleEvent("wake lock released")
            }
        } catch (throwable: Throwable) {
            recordLifecycleEvent(
                "wake lock release failed: " +
                    (throwable.message ?: throwable::class.java.simpleName),
            )
        }
    }

    private fun buildCollectingNotification(intent: Intent?): Notification {
        val requestedDurationMs = intent?.getLongExtra(EXTRA_DURATION_MS, 0L) ?: 0L
        val body = if (requestedDurationMs > 0L) {
            getString(
                R.string.feedback_diagnostic_notification_collecting_body,
            ) + " (" + (requestedDurationMs / 1_000L) + "s)"
        } else {
            getString(R.string.feedback_diagnostic_notification_collecting_body)
        }
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(getString(R.string.feedback_diagnostic_notification_collecting))
            .setContentText(body)
            .setOngoing(true)
            .setCategory(Notification.CATEGORY_SERVICE)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "diagnostic"
        private const val NOTIFICATION_ID = 0xD150
        private const val FINISHED_NOTIFICATION_ID = 0xD151
        private const val EXTRA_DURATION_MS = "duration_ms"
        private const val WAKE_LOCK_TIMEOUT_MS = PerfettoTrace.MAX_CAPTURE_DURATION_MS + 60_000L
        private val lifecycleEvents = ConcurrentLinkedQueue<String>()

        internal fun start(context: Context, durationMs: Long): ForegroundServiceStartResult {
            return try {
                val configStore = ConfigStoreFactory.createLocalModuleConfigStore(context)
                if (!DiagnosticForegroundPolicy.shouldStart(configStore.diagnosticForegroundNotificationEnabled)) {
                    return ForegroundServiceStartResult.DisabledByPreference
                }
                val intent = Intent(context, DiagnosticForegroundService::class.java)
                    .putExtra(EXTRA_DURATION_MS, durationMs)
                context.startForegroundService(intent)
                ForegroundServiceStartResult.Requested
            } catch (throwable: Throwable) {
                ForegroundServiceStartResult.Failed(throwable)

            }
        }

        fun stop(context: Context) {
            try {
                context.stopService(Intent(context, DiagnosticForegroundService::class.java))
            } catch (throwable: Throwable) {
                recordLifecycleEvent(
                    "diagnostic foreground service stop failed: " +
                        (throwable.message ?: throwable::class.java.simpleName),
                )
            }
        }

        fun postFinishedNotification(context: Context): Throwable? {
            return try {
                val configStore = ConfigStoreFactory.createLocalModuleConfigStore(context)
                if (!configStore.notificationsEnabled) {
                    return null
                }
                ensureNotificationChannel(context)
                // CLEAR_TOP alone recreates a standard-mode MainActivity and drops the ready package.
                val launchIntent = Intent(context, MainActivity::class.java)
                    .addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK or
                            Intent.FLAG_ACTIVITY_CLEAR_TOP or
                            Intent.FLAG_ACTIVITY_SINGLE_TOP,
                    )
                val pendingIntent = PendingIntent.getActivity(
                    context,
                    FINISHED_NOTIFICATION_ID,
                    launchIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
                val notification = Notification.Builder(context, CHANNEL_ID)
                    .setSmallIcon(R.mipmap.ic_launcher)
                    .setContentTitle(context.getString(R.string.feedback_diagnostic_notification_finished))
                    .setContentText(context.getString(R.string.feedback_diagnostic_notification_finished_body))
                    .setContentIntent(pendingIntent)
                    .setAutoCancel(true)
                    .setCategory(Notification.CATEGORY_STATUS)
                    .build()
                val manager = context.getSystemService(NotificationManager::class.java)
                manager.notify(FINISHED_NOTIFICATION_ID, notification)
                null
            } catch (throwable: Throwable) {
                throwable
            }
        }

        fun drainLifecycleEvents(): List<String> {
            val events = ArrayList<String>()
            while (true) {
                val event = lifecycleEvents.poll() ?: break
                events += event
            }
            return events
        }

        private fun ensureNotificationChannel(context: Context) {
            val manager = context.getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    context.getString(R.string.feedback_diagnostic_notification_channel),
                    NotificationManager.IMPORTANCE_LOW,
                ),
            )
        }

        private fun recordLifecycleEvent(event: String) {
            val timestamp = SimpleDateFormat("HH:mm:ss.SSS", Locale.US).format(Date())
            lifecycleEvents += "$timestamp source=diagnostic-foreground-service stage=$event"
        }
    }
}
