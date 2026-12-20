package io.github.kwensiu.dpis.templates

import io.github.kwensiu.dpis.SourceSmokeTestPaths
import org.junit.Assert.assertTrue
import org.junit.Test

class QuickTemplateApplyWiringTest {
    @Test
    fun templateWorkspaceUsesReadinessAwareApplyAdapter() {
        val workspace = SourceSmokeTestPaths.read(
            "src/main/java/io/github/kwensiu/dpis/templates/ui/TemplateWorkspaceCoordinator.kt",
        ).replace("\r\n", "\n")

        assertTrue(
            workspace.contains(
                "QuickTemplateApplyAdapters.from(\n" +
                        "            host.hookConfigStore(),\n" +
                        "            DpisApplication::isXposedConfigReady",
            ),
        )
    }
}
