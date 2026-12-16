package io.github.kwensiu.dpis.runtime.installpolicy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppProcessInstallPolicyTest {
    @Test
    fun unconfiguredPackageSkipsBeforeDisabledOrSecondaryProcessChecks() {
        val decision = decide(
            packageConfigured = false,
            dpisEnabled = false,
        )

        assertEquals(AppProcessInstallPolicy.SkipReason.UNCONFIGURED, decision.skipReason)
        assertFalse(decision.secondaryViewportSuppressed)
        assertNull(decision.suppressedViewportMode)
    }

    @Test
    fun disabledPackageSkipsBeforeSecondaryProcessSuppression() {
        val decision = decide(dpisEnabled = false)

        assertEquals(AppProcessInstallPolicy.SkipReason.DPIS_DISABLED, decision.skipReason)
        assertFalse(decision.secondaryViewportSuppressed)
        assertNull(decision.suppressedViewportMode)
    }

    @Test
    fun keepsPrimaryAndPackagePrefixedProcessesAndSuppressesOtherSecondaryProcesses() {
        assertFalse(decide(processName = PACKAGE_NAME).secondaryViewportSuppressed)
        assertFalse(decide(processName = "$PACKAGE_NAME:worker").secondaryViewportSuppressed)

        val secondary = decide(
            processName = "$PACKAGE_NAME.worker",
            viewportMode = "system",
        )

        assertTrue(secondary.secondaryViewportSuppressed)
        assertEquals("system", secondary.suppressedViewportMode)
    }

    @Test
    fun requiresNonblankNamesAndEffectiveViewportForSuppression() {
        listOf(null, "", " \t").forEach { processName ->
            assertFalse(decide(processName = processName).secondaryViewportSuppressed)
        }
        listOf(null, "", " \t").forEach { packageName ->
            assertFalse(
                decide(
                    packageName = packageName,
                    processName = "$PACKAGE_NAME.worker",
                ).secondaryViewportSuppressed,
            )
        }
        assertFalse(
            decide(
                processName = "$PACKAGE_NAME.worker",
                effectiveViewportEnabled = false,
            ).secondaryViewportSuppressed,
        )
    }

    private fun decide(
        packageConfigured: Boolean = true,
        dpisEnabled: Boolean = true,
        packageName: String? = PACKAGE_NAME,
        processName: String? = "$PACKAGE_NAME:worker",
        effectiveViewportEnabled: Boolean = true,
        viewportMode: String? = "compat",
    ) = AppProcessInstallPolicy.decide(
        packageConfigured = packageConfigured,
        dpisEnabled = dpisEnabled,
        packageName = packageName,
        processName = processName,
        effectiveViewportEnabled = effectiveViewportEnabled,
        viewportMode = viewportMode,
    )

    private companion object {
        const val PACKAGE_NAME = "com.example.app"
    }
}
