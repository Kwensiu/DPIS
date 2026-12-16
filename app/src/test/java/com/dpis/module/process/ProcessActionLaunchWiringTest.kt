package com.dpis.module.process

import com.dpis.module.SourceSmokeTestPaths
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProcessActionLaunchWiringTest {
    @Test
    fun scopedStopAndHookReloadPublishProgressAndTerminalNotifications() {
        val scopeStop = SourceSmokeTestPaths.read(
            "src/main/java/com/dpis/module/process/ScopeStop.kt",
        )
        val dialogs = SourceSmokeTestPaths.read(
            "src/main/java/com/dpis/module/process/ui/RestartActionDialogs.kt",
        )
        val notifications = SourceSmokeTestPaths.read(
            "src/main/java/com/dpis/module/process/ui/RestartActionNotifications.kt",
        )

        assertTrue(scopeStop.contains("onProgress(stopped, index + 1, targets.size)"))
        assertTrue(scopeStop.contains("DpisApplication.xposedService"))
        assertTrue(scopeStop.contains("service.scope"))
        assertFalse(scopeStop.contains("/data/adb/lspd/config/modules_config.db"))
        assertTrue(dialogs.contains("beforeTargetStop = onBeforeTargetStop"))
        assertTrue(dialogs.contains("notifications.startScopeStopPreparation"))
        assertTrue(dialogs.contains("notifications.updateScopeStop"))
        assertTrue(dialogs.contains("notifications.finishScopeStop"))
        assertTrue(notifications.contains("stop_scope_notification_failure_body"))
        assertTrue(dialogs.contains("notifications.updateHookReload"))
        assertTrue(dialogs.contains("notifications.finishHookReload"))
        assertTrue(notifications.contains("Notification.ProgressStyle"))
        assertTrue(notifications.contains("ACTION_BUSY_NOTIFICATION_ID"))
    }

    @Test
    fun appLaunchUsesExplicitLauncherIntentAndNeverMonkey() {
        val handler = SourceSmokeTestPaths.read(
            "src/main/java/com/dpis/module/process/ui/ProcessActionHandler.kt",
        )

        assertFalse(handler.contains("monkey -p"))
        assertTrue(handler.contains("getLaunchIntentForPackage(packageName)"))
        assertTrue(handler.contains("activity.startActivity(launchIntent)"))

        val scopeStop = SourceSmokeTestPaths.read(
            "src/main/java/com/dpis/module/process/ScopeStop.kt",
        )
        assertTrue(scopeStop.contains("stopOne(target, beforeTargetStop)"))
        assertTrue(scopeStop.contains("RootAppProcessLauncher.buildForceStopCommand"))
    }
}
