package com.dpis.module.process.ui

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.annotation.RequiresApi
import com.dpis.module.R
import com.dpis.module.process.HookReloadOutcome
import com.dpis.module.runtime.ConfigStoreFactory
import com.dpis.module.process.HookReloadFailure
import com.dpis.module.process.HookReloadProgressSnapshot
import com.dpis.module.process.ScopeStop

internal class RestartActionNotifications(context: Context) {
    private val context = context.applicationContext
    private val manager = context.getSystemService(NotificationManager::class.java)
    private val configStore = ConfigStoreFactory.createLocalModuleConfigStore(this.context)
    private var notificationsEnabled = false
    private var permissionHintShown = false

    @Synchronized
    fun startHookReload(total: Int, onNotificationsUnavailable: () -> Unit) {
        if (!configStore.notificationsEnabled || !configStore.hookReloadNotificationsEnabled) return
        ensureChannel()
        notificationsEnabled = canPostNotifications()
        if (!notificationsEnabled) {
            showPermissionHint(onNotificationsUnavailable)
            return
        }
        notify(
            HOOK_RELOAD_NOTIFICATION_ID,
            progressNotification(
                R.string.restart_hook_notification_progress_title,
                context.getString(R.string.restart_hook_notification_progress_body, 0, total),
                completed = 0,
                total = total,
            ),
            onNotificationsUnavailable,
        )
    }

    @Synchronized
    fun updateHookReload(
        progress: HookReloadProgressSnapshot,
        onNotificationsUnavailable: () -> Unit,
    ) {
        if (!configStore.notificationsEnabled || !configStore.hookReloadNotificationsEnabled) {
            manager.cancel(HOOK_RELOAD_NOTIFICATION_ID)
            notificationsEnabled = false
            return
        }
        if (!notificationsEnabled) return
        notify(
            HOOK_RELOAD_NOTIFICATION_ID,
            progressNotification(
                R.string.restart_hook_notification_progress_title,
                context.getString(
                    R.string.restart_hook_notification_progress_body,
                    progress.completed,
                    progress.total,
                ),
                progress.completed,
                progress.total,
            ),
            onNotificationsUnavailable,
        )
    }

    @Synchronized
    fun finishHookReload(
        outcome: HookReloadOutcome,
        onNotificationsUnavailable: () -> Unit,
    ) {
        if (!configStore.notificationsEnabled || !configStore.hookReloadNotificationsEnabled) {
            manager.cancel(HOOK_RELOAD_NOTIFICATION_ID)
            notificationsEnabled = false
            return
        }
        ensureChannel()
        if (!notificationsEnabled) {
            notificationsEnabled = canPostNotifications()
        }
        if (!notificationsEnabled) {
            showPermissionHint(onNotificationsUnavailable)
            return
        }

        val (title, body) = when (outcome) {
            HookReloadOutcome.FrameworkInactive -> R.string.restart_hook_notification_failure_title to
                context.getString(R.string.restart_hook_notification_framework_inactive)
            is HookReloadOutcome.NotStarted -> notStartedText(outcome.reason)
            is HookReloadOutcome.Finished -> finishedText(outcome.progress)
        }
        notify(HOOK_RELOAD_NOTIFICATION_ID, resultNotification(title, body), onNotificationsUnavailable)
    }

    @Synchronized
    fun failHookReloadUnexpectedly(onNotificationsUnavailable: () -> Unit) {
        if (!configStore.notificationsEnabled || !configStore.hookReloadNotificationsEnabled) return
        ensureChannel()
        if (!notificationsEnabled) notificationsEnabled = canPostNotifications()
        if (!notificationsEnabled) {
            showPermissionHint(onNotificationsUnavailable)
            return
        }
        notify(
            HOOK_RELOAD_NOTIFICATION_ID,
            resultNotification(
                R.string.restart_hook_notification_failure_title,
                R.string.restart_hook_notification_unexpected,
            ),
            onNotificationsUnavailable,
        )
    }

    @Synchronized
    fun startScopeStopPreparation(onNotificationsUnavailable: () -> Unit) {
        if (!configStore.notificationsEnabled || !configStore.scopeStopNotificationsEnabled) return
        ensureChannel()
        notificationsEnabled = canPostNotifications()
        if (!notificationsEnabled) {
            showPermissionHint(onNotificationsUnavailable)
            return
        }
        notify(
            SCOPE_STOP_NOTIFICATION_ID,
            baseNotification(
                R.string.stop_scope_notification_progress_title,
                context.getString(R.string.stop_scope_notification_preparing_body),
                ongoing = true,
                Notification.CATEGORY_PROGRESS,
            ).setProgress(0, 0, true).build(),
            onNotificationsUnavailable,
        )
    }

    @Synchronized
    fun startScopeStop(total: Int, onNotificationsUnavailable: () -> Unit) {
        if (!configStore.notificationsEnabled || !configStore.scopeStopNotificationsEnabled) return
        ensureChannel()
        notificationsEnabled = canPostNotifications()
        if (!notificationsEnabled) {
            showPermissionHint(onNotificationsUnavailable)
            return
        }
        notify(
            SCOPE_STOP_NOTIFICATION_ID,
            progressNotification(
                R.string.stop_scope_notification_progress_title,
                context.getString(R.string.stop_scope_notification_progress_body, 0, total, 0),
                completed = 0,
                total = total,
            ),
            onNotificationsUnavailable,
        )
    }

    @Synchronized
    fun updateScopeStop(
        stopped: Int,
        completed: Int,
        total: Int,
        onNotificationsUnavailable: () -> Unit,
    ) {
        if (!configStore.notificationsEnabled || !configStore.scopeStopNotificationsEnabled) {
            manager.cancel(SCOPE_STOP_NOTIFICATION_ID)
            notificationsEnabled = false
            return
        }
        if (!notificationsEnabled) return
        notify(
            SCOPE_STOP_NOTIFICATION_ID,
            progressNotification(
                R.string.stop_scope_notification_progress_title,
                context.getString(R.string.stop_scope_notification_progress_body, stopped, total, completed),
                completed,
                total,
            ),
            onNotificationsUnavailable,
        )
    }

    @Synchronized
    fun finishScopeStop(result: ScopeStop.Result, onNotificationsUnavailable: () -> Unit) {
        if (!configStore.notificationsEnabled || !configStore.scopeStopNotificationsEnabled) {
            manager.cancel(SCOPE_STOP_NOTIFICATION_ID)
            notificationsEnabled = false
            return
        }
        ensureChannel()
        if (!notificationsEnabled) notificationsEnabled = canPostNotifications()
        if (!notificationsEnabled) {
            showPermissionHint(onNotificationsUnavailable)
            return
        }

        val successful = result.error == null && !result.requiresRoot &&
            !result.noEligibleTargets && result.failed == 0
        val body = when {
            result.requiresRoot -> context.getString(R.string.stop_scope_root_required)
            result.error != null -> context.getString(R.string.stop_scope_notification_operation_failed)
            result.noEligibleTargets -> context.getString(R.string.stop_scope_notification_empty)
            successful -> context.getString(R.string.stop_scope_notification_success_body, result.stopped)
            else -> context.getString(
                R.string.stop_scope_notification_failure_body,
                result.stopped,
                result.total,
                result.failed,
            )
        }
        val title = when {
            successful -> R.string.stop_scope_notification_success_title
            result.noEligibleTargets -> R.string.stop_scope_notification_empty_title
            else -> R.string.stop_scope_notification_failure_title
        }
        notify(
            SCOPE_STOP_NOTIFICATION_ID,
            resultNotification(
                title,
                body,
            ),
            onNotificationsUnavailable,
        )
    }

    @Synchronized
    fun postHookReloadBusy(onNotificationsUnavailable: () -> Unit) {
        postActionBusy(configStore.hookReloadNotificationsEnabled, onNotificationsUnavailable)
    }

    @Synchronized
    fun postScopeStopBusy(onNotificationsUnavailable: () -> Unit) {
        postActionBusy(configStore.scopeStopNotificationsEnabled, onNotificationsUnavailable)
    }

    private fun postActionBusy(categoryEnabled: Boolean, onNotificationsUnavailable: () -> Unit) {
        if (!configStore.notificationsEnabled || !categoryEnabled) return
        ensureChannel()
        if (!canPostNotifications()) {
            showPermissionHint(onNotificationsUnavailable)
            return
        }
        notify(
            ACTION_BUSY_NOTIFICATION_ID,
            resultNotification(R.string.process_action_notification_busy_title, R.string.restart_action_busy),
            onNotificationsUnavailable,
        )
    }

    private fun progressNotification(
        titleResId: Int,
        body: String,
        completed: Int,
        total: Int,
    ): Notification {
        val builder = baseNotification(
            titleResId,
            body,
            ongoing = true,
            Notification.CATEGORY_PROGRESS,
        )
        if (Build.VERSION.SDK_INT >= ANDROID_16_API && canRequestPromotion()) {
            return progressStyleNotification(builder, completed, total)
        }
        return builder.setProgress(total, completed, false).build()
    }

    @RequiresApi(ANDROID_16_API)
    private fun progressStyleNotification(
        builder: Notification.Builder,
        completed: Int,
        total: Int,
    ): Notification = builder
        .setRequestPromotedOngoing(true)
        .setStyle(
            Notification.ProgressStyle()
                .setProgressSegments(listOf(Notification.ProgressStyle.Segment(total)))
                .setProgress(completed)
                .setStyledByProgress(true),
        )
        .build()

    private fun resultNotification(titleResId: Int, body: String) = baseNotification(
        titleResId,
        body,
        ongoing = false,
        Notification.CATEGORY_STATUS,
    ).build()

    private fun resultNotification(titleResId: Int, bodyResId: Int) =
        resultNotification(titleResId, context.getString(bodyResId))

    private fun baseNotification(
        titleResId: Int,
        body: String,
        ongoing: Boolean,
        category: String,
    ) = Notification.Builder(context, CHANNEL_ID)
        .setSmallIcon(R.mipmap.ic_launcher)
        .setContentTitle(context.getString(titleResId))
        .setContentText(body)
        .setCategory(category)
        .setShowWhen(false)
        .setOnlyAlertOnce(true)
        .setOngoing(ongoing)
        .setAutoCancel(!ongoing)

    private fun notify(
        notificationId: Int,
        notification: Notification,
        onNotificationsUnavailable: () -> Unit,
    ) {
        try {
            manager.notify(notificationId, notification)
        } catch (_: SecurityException) {
            notificationsEnabled = false
            showPermissionHint(onNotificationsUnavailable)
        }
    }

    private fun canPostNotifications(): Boolean = manager.areNotificationsEnabled() &&
        (Build.VERSION.SDK_INT < ANDROID_13_API ||
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) &&
        manager.getNotificationChannel(CHANNEL_ID)?.importance != NotificationManager.IMPORTANCE_NONE

    @RequiresApi(ANDROID_16_API)
    private fun canRequestPromotion(): Boolean = try {
        manager.canPostPromotedNotifications()
    } catch (_: SecurityException) {
        false
    }

    private fun ensureChannel() {
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                context.getString(R.string.process_action_notification_channel),
                NotificationManager.IMPORTANCE_LOW,
            ),
        )
    }

    private fun showPermissionHint(onNotificationsUnavailable: () -> Unit) {
        if (permissionHintShown) return
        permissionHintShown = true
        onNotificationsUnavailable()
    }

    private fun notStartedText(reason: HookReloadOutcome.NotStarted.Reason): Pair<Int, String> =
        R.string.restart_hook_notification_failure_title to context.getString(
            when (reason) {
                HookReloadOutcome.NotStarted.Reason.LEGACY_BUILD -> R.string.restart_hook_notification_legacy
                HookReloadOutcome.NotStarted.Reason.API_UNSUPPORTED -> R.string.restart_hook_notification_api_unsupported
                HookReloadOutcome.NotStarted.Reason.QUERY_UNSUPPORTED,
                HookReloadOutcome.NotStarted.Reason.QUERY_FAILED -> R.string.restart_hook_notification_query_failed
                HookReloadOutcome.NotStarted.Reason.NO_TARGETS -> R.string.restart_hook_notification_no_targets
            },
        )

    private fun finishedText(progress: HookReloadProgressSnapshot): Pair<Int, String> =
        if (progress.unsuccessful == 0 && progress.unconfirmed == 0) {
            R.string.restart_hook_notification_success_title to context.getString(
                R.string.restart_hook_notification_success_body,
                progress.total,
            )
        } else {
            val reason = progress.representativeFailureReason ?: HookReloadFailure.Reason.UNCONFIRMED
            R.string.restart_hook_notification_failure_title to context.getString(
                R.string.restart_hook_notification_failure_body,
                progress.total - progress.unsuccessful - progress.unconfirmed,
                progress.total,
                progress.unsuccessful,
                progress.unconfirmed,
                formatFailureReason(reason, progress.firstFailure?.detail),
            )
        }

    private fun formatFailureReason(reason: HookReloadFailure.Reason, detail: String?): String {
        val reasonText = context.getString(failureReasonText(reason))
        return detail?.let {
            context.getString(R.string.restart_hook_notification_failure_reason_with_detail, reasonText, it)
        } ?: reasonText
    }

    private fun failureReasonText(reason: HookReloadFailure.Reason): Int = when (reason) {
        HookReloadFailure.Reason.REFUSED -> R.string.restart_hook_notification_reason_refused
        HookReloadFailure.Reason.FRAMEWORK_FAILED -> R.string.restart_hook_notification_reason_failed
        HookReloadFailure.Reason.UNSUPPORTED -> R.string.restart_hook_notification_reason_unsupported
        HookReloadFailure.Reason.IN_PROGRESS -> R.string.restart_hook_notification_reason_in_progress
        HookReloadFailure.Reason.PROCESS_DIED -> R.string.restart_hook_notification_reason_process_died
        HookReloadFailure.Reason.SUBMISSION_FAILED -> R.string.restart_hook_notification_reason_submission_failed
        HookReloadFailure.Reason.UNCONFIRMED -> R.string.restart_hook_notification_reason_unconfirmed
    }

    private companion object {
        private const val CHANNEL_ID = "process_actions"
        private const val HOOK_RELOAD_NOTIFICATION_ID = 0xD152
        private const val SCOPE_STOP_NOTIFICATION_ID = 0xD153
        private const val ACTION_BUSY_NOTIFICATION_ID = 0xD154
        private const val ANDROID_13_API = 33
        private const val ANDROID_16_API = 36
    }
}
