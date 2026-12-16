package io.github.kwensiu.dpis.process

import io.github.kwensiu.dpis.R
import io.github.kwensiu.dpis.process.ui.ProcessActionHandler

/** Root and system-app confirmation rules for process actions. */
internal object ProcessActionPolicy {
    fun requiresRoot(action: ProcessActionHandler.Action): Boolean =
        action == ProcessActionHandler.Action.RESTART ||
            action == ProcessActionHandler.Action.STOP

    fun requiresSystemAppConfirmation(
        systemApp: Boolean,
        action: ProcessActionHandler.Action,
    ): Boolean = systemApp && action != ProcessActionHandler.Action.START

    fun rootRequiredMessageResId(action: ProcessActionHandler.Action): Int =
        if (action == ProcessActionHandler.Action.STOP) {
            R.string.dialog_process_stop_requires_root
        } else {
            R.string.dialog_process_restart_requires_root
        }
}
