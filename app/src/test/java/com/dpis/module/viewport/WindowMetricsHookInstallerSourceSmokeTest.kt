package com.dpis.module.viewport

import com.dpis.module.SourceSmokeTestPaths

import org.junit.Assert.assertTrue
import org.junit.Test

class WindowMetricsHookInstallerSourceSmokeTest {
    @Test
    fun frameworkInstallerRoutesWindowMetricsHooksThroughBackend() {
        val source = SourceSmokeTestPaths.read(
            "src/main/java/com/dpis/module/runtime/window/WindowMetricsHookInstaller.kt",
        )

        assertTrue(
            source.contains("HookCapabilitiesResolver.fromBackend(xposed)") &&
                    source.contains("xposed.hook(")
        )
    }
}
