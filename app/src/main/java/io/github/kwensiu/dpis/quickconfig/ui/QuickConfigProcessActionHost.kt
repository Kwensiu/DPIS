package io.github.kwensiu.dpis.quickconfig.ui

import io.github.kwensiu.dpis.appconfig.AppConfigProcessAction
import io.github.kwensiu.dpis.applist.AppListItem
import io.github.kwensiu.dpis.process.ui.ProcessActionHandler
import io.github.kwensiu.dpis.quickconfig.QuickConfigActivity
import io.github.kwensiu.dpis.runtime.hyperos.HyperOsNativeProxyFacade

/** Owns the Quick Config process-action sequence, including optional HyperOS restart preparation. */
internal class QuickConfigProcessActionHost(
    private val activity: QuickConfigActivity,
    runtimeHost: QuickConfigRuntimeHost,
) {
    private val hyperOsNativeProxy = HyperOsNativeProxyFacade(
        activity,
        activity::showToast,
        { activity.runOnUiThread(it) },
    )
    private val processActionHandler = ProcessActionHandler(
        activity,
        { packageName -> runtimeHost.syncRuntimePropertiesForTargetLaunch(packageName) },
    ) { actionLabel, appLabel, onConfirm ->
        activity.presentation?.show(
            QuickConfigDialog.ProcessAction(actionLabel, appLabel) { onConfirm.run() },
        )
    }

    fun execute(item: AppListItem?, action: AppConfigProcessAction) {
        // Re-prepare before restart because APK updates can stale the bind mount.
        hyperOsNativeProxy.runAfterOptionalRestartPrepare(
            item,
            activity.hookConfigStore,
            action == AppConfigProcessAction.RESTART,
        ) {
            val processAction = when (action) {
                AppConfigProcessAction.START -> ProcessActionHandler.Action.START
                AppConfigProcessAction.RESTART -> ProcessActionHandler.Action.RESTART
                AppConfigProcessAction.STOP -> ProcessActionHandler.Action.STOP
            }
            if (item != null) processActionHandler.execute(item, processAction)
        }
    }
}
