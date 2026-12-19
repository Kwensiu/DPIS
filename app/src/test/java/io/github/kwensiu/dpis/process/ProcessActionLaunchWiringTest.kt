package io.github.kwensiu.dpis.process

import io.github.kwensiu.dpis.SourceSmokeTestPaths
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProcessActionLaunchWiringTest {
    @Test
    fun scopeStopUsesOneRootCommandForAllTargets() {
        val scopeStop = SourceSmokeTestPaths.read(
            "src/main/java/io/github/kwensiu/dpis/process/ScopeStop.kt",
        )

        assertEquals(1, scopeStop.split("root.run(").size - 1)
    }

    @Test
    fun scopedStopKeepsTerminalNotificationAndHookReloadProgressNotification() {
        val scopeStop = SourceSmokeTestPaths.read(
            "src/main/java/io/github/kwensiu/dpis/process/ScopeStop.kt",
        )
        val dialogs = SourceSmokeTestPaths.read(
            "src/main/java/io/github/kwensiu/dpis/process/ui/RestartActionDialogs.kt",
        )
        val notifications = SourceSmokeTestPaths.read(
            "src/main/java/io/github/kwensiu/dpis/process/ui/RestartActionNotifications.kt",
        )

        assertFalse(scopeStop.contains("onProgress(stopped, index + 1, targets.size)"))
        assertFalse(scopeStop.contains("onStarted(targets.size)"))
        assertTrue(scopeStop.contains("readScope({ service.scope }"))
        assertTrue(dialogs.contains("ScopeStop(activity).stop("))
        val homeSession = SourceSmokeTestPaths.read(
            "src/main/java/io/github/kwensiu/dpis/home/ui/HomeWorkspaceSession.kt",
        )
        assertTrue(homeSession.contains("override fun stopScope() = restartDialogs.stopScope()"))
        val application = SourceSmokeTestPaths.read("src/main/java/io/github/kwensiu/dpis/DpisApplication.kt")
        assertTrue(application.contains("clearStaleScopeStopProgressNotification(this)"))
        assertTrue(dialogs.contains("notifications.finishScopeStop"))
        assertFalse(dialogs.contains("startScopeStopPreparation"))
        assertFalse(dialogs.contains("startScopeStop("))
        assertFalse(dialogs.contains("updateScopeStop"))
        assertFalse(notifications.contains("stop_scope_notification_progress_"))
        assertTrue(notifications.contains("stop_scope_notification_failure_body"))
        assertTrue(dialogs.contains("notifications.updateHookReload"))
        assertTrue(dialogs.contains("notifications.finishHookReload"))
        assertTrue(notifications.contains("Notification.ProgressStyle"))
        assertTrue(notifications.contains("setShortCriticalText(\"" + '$' + "completed/" + '$' + "total\")"))
        assertTrue(notifications.contains("resultNotification("))
        assertTrue(notifications.contains("ACTION_BUSY_NOTIFICATION_ID"))
        assertTrue(notifications.contains("notification.notification.flags and Notification.FLAG_ONGOING_EVENT != 0"))
    }

    @Test
    fun appLaunchUsesExplicitLauncherIntentAndNeverMonkey() {
        val handler = SourceSmokeTestPaths.read(
            "src/main/java/io/github/kwensiu/dpis/process/ui/ProcessActionHandler.kt",
        )

        assertFalse(handler.contains("monkey -p"))
        assertTrue(handler.contains("getLaunchIntentForPackage(packageName)"))
        assertTrue(handler.contains("activity.startActivity(launchIntent)"))

        val scopeStop = SourceSmokeTestPaths.read(
            "src/main/java/io/github/kwensiu/dpis/process/ScopeStop.kt",
        )
        assertTrue(scopeStop.contains("RootAppProcessLauncher.buildForceStopCommand"))
    }
}
