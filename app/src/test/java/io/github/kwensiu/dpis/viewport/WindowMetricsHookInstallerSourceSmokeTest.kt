package io.github.kwensiu.dpis.viewport

import io.github.kwensiu.dpis.SourceSmokeTestPaths

import org.junit.Assert.assertTrue
import org.junit.Test

class WindowMetricsHookInstallerSourceSmokeTest {
    @Test
    fun frameworkInstallerRoutesWindowMetricsHooksThroughBackend() {
        val source = SourceSmokeTestPaths.read(
            "src/main/java/io/github/kwensiu/dpis/runtime/window/WindowMetricsHookInstaller.kt",
        )

        assertTrue(
            source.contains("HookCapabilitiesResolver.fromBackend(xposed)") &&
                    source.contains("xposed.hook(")
        )
    }
}
