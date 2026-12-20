package io.github.kwensiu.dpis.runtime.ui

import io.github.kwensiu.dpis.SourceSmokeTestPaths
import org.junit.Assert.assertTrue
import org.junit.Test

class RuntimeReloadNoticeSourceSmokeTest {
    @Test
    fun noticeIsPersistedWhenShownAndCanStillBeDismissedFreely() {
        val advisor = read("src/main/java/io/github/kwensiu/dpis/runtime/lifecycle/ModuleRuntimeReloadAdvisor.kt")
        val coordinator = read(
            "src/main/java/io/github/kwensiu/dpis/runtime/ui/ModuleRuntimeReloadNoticeCoordinator.kt",
        )
        val dialog = read(
            "src/main/java/io/github/kwensiu/dpis/runtime/ui/ModuleRuntimeReloadComposeDialog.kt",
        )

        assertTrue(advisor.contains(".commit()"))
        assertTrue(coordinator.contains("ModuleRuntimeReloadAdvisor.markReloadAdviceShown(host)"))
        assertTrue(coordinator.contains("if (!host.isChangingConfigurations)"))
        assertTrue(dialog.contains("overlay.setOnDismissListener(onDismissed)"))
        assertTrue(dialog.contains("ComposeOverlay.show(activity)"))
        assertTrue(dialog.contains("ModalDialog(onDismissRequest = dismiss)"))
        assertTrue(dialog.contains("testTag(\"runtime-reload-notice-ack\")"))
    }

    private fun read(relativePath: String): String = SourceSmokeTestPaths.read(relativePath)
}
