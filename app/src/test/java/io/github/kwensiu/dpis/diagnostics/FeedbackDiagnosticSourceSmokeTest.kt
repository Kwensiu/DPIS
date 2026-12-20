package io.github.kwensiu.dpis.diagnostics

import io.github.kwensiu.dpis.SourceSmokeTestPaths
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Keeps only the lifecycle and framework-bound wiring contracts that the JVM
 * harness cannot invoke directly. Pure diagnostic behavior is tested through
 * the callable policy, parser, transport, and export APIs.
 */
class FeedbackDiagnosticSourceSmokeTest {
    @Test
    fun composeEditorExposesFeedbackDiagnosticEntry() {
        assertTrue(
            read("src/main/java/io/github/kwensiu/dpis/appconfig/ui/ComposeAppEditorActivityGateway.kt")
                .contains("feedbackDiagnostic?.showPreparation("),
        )
    }

    @Test
    fun feedbackDiagnosticOwnsSessionOutsideActivity() {
        assertTrue(
            read("src/main/java/io/github/kwensiu/dpis/ui/MainStartupSession.kt")
                .contains("FeedbackDiagnosticActivitySession("),
        )
    }

    @Test
    fun feedbackDiagnosticPublishesRuntimeEventsThroughTransport() {
        assertTrue(
            read("src/main/java/io/github/kwensiu/dpis/diagnostics/DpisLog.kt")
                .contains("RuntimeEvents.recordDpisLog("),
        )
    }

    @Test
    fun feedbackDiagnosticRestartsTargetThroughRootLauncher() {
        assertTrue(
            read("src/main/java/io/github/kwensiu/dpis/diagnostics/ui/FeedbackDiagnosticActivitySession.kt")
                .contains("launcher.restartForDiagnostic(packageName)"),
        )
    }

    @Test
    fun feedbackDiagnosticReadsForegroundThroughRootSnapshot() {
        assertTrue(
            read("src/main/java/io/github/kwensiu/dpis/diagnostics/device/ForegroundAppReader.kt")
                .contains("dumpsys activity activities"),
        )
    }

    @Test
    fun feedbackDiagnosticRecordsForegroundServiceStartupOutcome() {
        val coordinator = read("src/main/java/io/github/kwensiu/dpis/diagnostics/Coordinator.kt")
        assertTrue(coordinator.contains("diagnostic foreground service skipped: disabled by preference"))
        assertTrue(coordinator.contains("diagnostic foreground service start requested"))
        assertTrue(coordinator.contains("diagnostic foreground service start failed:"))
    }

    @Test
    fun foregroundServiceLimitsEntryFailureReportingToStartForegroundCall() {
        val service = read("src/main/java/io/github/kwensiu/dpis/diagnostics/device/DiagnosticForegroundService.kt")
        val entry = service.substringAfter("override fun onStartCommand(").substringBefore("override fun onDestroy()")
        val startForegroundIndex = entry.indexOf("startForeground(")
        val foregroundFailureIndex = entry.indexOf("recordForegroundEntryFailure(throwable)")
        val wakeLockIndex = entry.indexOf("acquireWakeLock()")
        assertTrue(service.contains("diagnostic foreground service entered foreground"))
        assertTrue(service.contains("diagnostic foreground service foreground entry failed:"))
        assertTrue(service.contains("diagnostic foreground service notification creation failed:"))
        assertTrue(startForegroundIndex >= 0)
        assertTrue(foregroundFailureIndex > startForegroundIndex)
        assertTrue(wakeLockIndex > foregroundFailureIndex)
    }

    @Test
    fun foregroundServiceStopFailureIsRecordedWithoutReturningAnUnusedError() {
        val service = read("src/main/java/io/github/kwensiu/dpis/diagnostics/device/DiagnosticForegroundService.kt")
        val stop = service.substringAfter("fun stop(context: Context)").substringBefore("fun postFinishedNotification")
        assertTrue(stop.contains("diagnostic foreground service stop failed:"))
        assertTrue(!stop.contains("Throwable?"))
    }

    @Test
    fun diagnosticStopsForegroundServiceBeforePackagingAndNotifiesOnlyAfterSuccess() {
        val coordinator = read("src/main/java/io/github/kwensiu/dpis/diagnostics/Coordinator.kt")
        val session = read("src/main/java/io/github/kwensiu/dpis/diagnostics/Session.kt")
        val finish = coordinator.substringAfter("private fun requestFinish(").substringBefore("private fun failForMissingRoot")
        val buildPackage = session.substringAfter("private fun buildPackage(").substringBefore("private fun appendFinishedNotificationEvent")
        val packageCompletion = buildPackage.substringAfter("mainHandler.post {")
        val failureBranchStart = packageCompletion.indexOf("if (built == null) {")
        val successBranchStart = packageCompletion.indexOf("} else {", failureBranchStart)
        val failureBranch = packageCompletion.substring(failureBranchStart, successBranchStart)
        val successBranch = packageCompletion.substring(successBranchStart)
        val stopIndex = finish.indexOf("host.stopFeedbackDiagnosticForegroundService()")
        val packagingIndex = finish.indexOf("packagingFuture = packagingExecutor.submit")
        assertTrue(stopIndex >= 0)
        assertTrue(packagingIndex >= 0)
        assertTrue(stopIndex < packagingIndex)
        assertTrue(failureBranchStart >= 0)
        assertTrue(successBranchStart > failureBranchStart)
        assertTrue(!failureBranch.contains("appendFinishedNotificationEvent(result)"))
        assertTrue(successBranch.contains("appendFinishedNotificationEvent(result)"))
    }

    @Test
    fun feedbackDiagnosticResultWiresShareActionToPackagedEvidence() {
        assertTrue(
            read("src/main/java/io/github/kwensiu/dpis/diagnostics/ui/ResultSheet.kt")
                .contains("host.shareFeedbackDiagnostic(diagnosticPackage)"),
        )
    }

    private fun read(relativePath: String): String =
        SourceSmokeTestPaths.read(relativePath).replace("\r\n", "\n")
}
