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
    fun feedbackDiagnosticResultWiresShareActionToPackagedEvidence() {
        assertTrue(
            read("src/main/java/io/github/kwensiu/dpis/diagnostics/ui/ResultSheet.kt")
                .contains("host.shareFeedbackDiagnostic(diagnosticPackage)"),
        )
    }

    private fun read(relativePath: String): String =
        SourceSmokeTestPaths.read(relativePath).replace("\r\n", "\n")
}
