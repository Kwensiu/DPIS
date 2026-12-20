package io.github.kwensiu.dpis.process.ui

import io.github.kwensiu.dpis.MainActivity
import io.github.kwensiu.dpis.appconfig.AppConfigProcessAction
import io.github.kwensiu.dpis.applist.AppListItem
import io.github.kwensiu.dpis.ui.MainComposeShellHost

/** Owns process action UI and adapts editor actions to the process handler. */
class ProcessActionHost(
    activity: MainActivity,
    beforeTargetLaunch: (String) -> String?,
    composeShell: () -> MainComposeShellHost?,
) {
    private val processActionHandler = ProcessActionHandler(
        activity,
        beforeTargetLaunch,
        ProcessActionConfirm(activity) { composeShell() },
    )

    fun execute(item: AppListItem, action: AppConfigProcessAction) {
        val mappedAction = when (action) {
            AppConfigProcessAction.START -> ProcessActionHandler.Action.START
            AppConfigProcessAction.RESTART -> ProcessActionHandler.Action.RESTART
            AppConfigProcessAction.STOP -> ProcessActionHandler.Action.STOP
        }
        processActionHandler.execute(item, mappedAction)
    }
}
