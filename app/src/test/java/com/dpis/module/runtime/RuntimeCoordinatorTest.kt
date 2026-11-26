package com.dpis.module.runtime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RuntimeCoordinatorTest {
    @Test
    fun systemServerAndAppProcessAttemptsRemainIndependent() {
        val coordinator = RuntimeCoordinator()
        val system = coordinator.handle(
            RuntimeLifecycleEvent(
                RuntimePhase.SYSTEM_SERVER_STARTING,
                RuntimeHost.SYSTEM_SERVER,
                "system",
                classLoader = RuntimeClassLoaderRef(Any()),
            ),
        )
        assertTrue(system.decisions.any { it is RuntimeDecision.InstallSystemServer })
        coordinator.reportInstallOutcome(
            RuntimeHost.SYSTEM_SERVER,
            RuntimeInstallOutcome.RETRYABLE_FAILURE
        )

        val app = coordinator.handle(
            RuntimeLifecycleEvent(
                RuntimePhase.PACKAGE_LOADED,
                RuntimeHost.APP_PROCESS,
                "com.example",
                "com.example",
            ),
        )

        assertTrue(app.decisions.any { it is RuntimeDecision.InstallAppProcess })
        assertFalse(coordinator.snapshot().systemServerInstallAttempted)
        assertTrue(coordinator.snapshot().appProcessInstallAttempted)
    }

    @Test
    fun api101CleansOldHandlesBeforeReinstallAndRetainsSystemServerLoader() {
        val coordinator = RuntimeCoordinator()
        val loader = RuntimeClassLoaderRef(Any())
        coordinator.handle(
            RuntimeLifecycleEvent(
                RuntimePhase.SYSTEM_SERVER_STARTING,
                RuntimeHost.SYSTEM_SERVER,
                "system",
                classLoader = loader,
            ),
        )
        val replay = coordinator.snapshot()

        val result = coordinator.handle(
            RuntimeLifecycleEvent(
                RuntimePhase.HOT_RELOADED,
                RuntimeHost.SYSTEM_SERVER,
                "system",
                replayState = replay,
                oldHookIds = listOf("old-id"),
            ),
        )

        assertTrue(result.decisions[0] is RuntimeDecision.CleanupOldGenerationHooks)
        assertTrue(result.decisions[1] is RuntimeDecision.ResetAppProcessHooks)
        val install =
            result.decisions.filterIsInstance<RuntimeDecision.InstallSystemServer>().single()
        assertEquals(loader, install.request.classLoader)
        assertTrue(install.request.retry)
        assertTrue(result.replayState.systemServerInstallAttempted)
        assertFalse(result.replayState.systemServerReconciliationPending)
    }

    @Test
    fun api102ReconcilesBeforeResetAndWaitsForOutcomeBeforeMarkingInstalled() {
        val coordinator = RuntimeCoordinator()
        val loader = RuntimeClassLoaderRef(Any())
        coordinator.handle(
            RuntimeLifecycleEvent(
                RuntimePhase.SYSTEM_SERVER_STARTING,
                RuntimeHost.SYSTEM_SERVER,
                "system",
                classLoader = loader,
            ),
        )
        val replay = coordinator.snapshot()
        val stableCapabilities = RuntimeCapabilities(
            apiLevel = 102,
            stableHookIds = true,
            hotReloadCallbacks = true,
        )

        val result = coordinator.handle(
            RuntimeLifecycleEvent(
                phase = RuntimePhase.HOT_RELOADED,
                host = RuntimeHost.SYSTEM_SERVER,
                processName = "system",
                capabilities = stableCapabilities,
                replayState = replay,
                oldHookIds = listOf("known-id"),
            ),
        )

        assertTrue(result.decisions[0] is RuntimeDecision.ReconcileSystemServerHooks)
        assertTrue(result.decisions[1] is RuntimeDecision.ResetAppProcessHooks)
        assertFalse(result.decisions.any { it is RuntimeDecision.CleanupOldGenerationHooks })
        assertFalse(result.decisions.any { it is RuntimeDecision.InstallSystemServer })
        assertFalse(result.replayState.systemServerInstallAttempted)
        assertTrue(result.replayState.systemServerReconciliationPending)
        assertTrue(
            coordinator.handle(
                RuntimeLifecycleEvent(
                    RuntimePhase.SYSTEM_SERVER_STARTING,
                    RuntimeHost.SYSTEM_SERVER,
                    "system"
                ),
            ).decisions.none { it is RuntimeDecision.InstallSystemServer })

        coordinator.reportInstallOutcome(RuntimeHost.SYSTEM_SERVER, RuntimeInstallOutcome.COMPLETE)
        assertTrue(coordinator.snapshot().systemServerInstallAttempted)
        assertFalse(coordinator.snapshot().systemServerReconciliationPending)
    }

    @Test
    fun failedApi102ReconciliationLeavesSystemServerEligibleForBaselineInstallRetry() {
        val coordinator = RuntimeCoordinator()
        val loader = RuntimeClassLoaderRef(Any())
        coordinator.handle(
            RuntimeLifecycleEvent(
                RuntimePhase.SYSTEM_SERVER_STARTING,
                RuntimeHost.SYSTEM_SERVER,
                "system",
                classLoader = loader,
            ),
        )
        val replay = coordinator.snapshot()
        coordinator.handle(
            RuntimeLifecycleEvent(
                phase = RuntimePhase.HOT_RELOADED,
                host = RuntimeHost.SYSTEM_SERVER,
                processName = "system",
                capabilities = RuntimeCapabilities(
                    102,
                    stableHookIds = true,
                    hotReloadCallbacks = true
                ),
                replayState = replay,
                oldHookIds = listOf("old-id"),
            ),
        )

        coordinator.reportInstallOutcome(
            RuntimeHost.SYSTEM_SERVER,
            RuntimeInstallOutcome.RETRYABLE_FAILURE
        )
        assertFalse(coordinator.snapshot().systemServerInstallAttempted)
        assertFalse(coordinator.snapshot().systemServerReconciliationPending)

        val retry = coordinator.handle(
            RuntimeLifecycleEvent(
                RuntimePhase.SYSTEM_SERVER_STARTING,
                RuntimeHost.SYSTEM_SERVER,
                "system"
            ),
        )
        val install =
            retry.decisions.filterIsInstance<RuntimeDecision.InstallSystemServer>().single()
        assertEquals(loader, install.request.classLoader)
    }

    @Test
    fun appProcessHotReloadWithoutReplayStateStillResetsAndReinstalls() {
        val coordinator = RuntimeCoordinator()
        coordinator.handle(
            RuntimeLifecycleEvent(
                RuntimePhase.PACKAGE_LOADED,
                RuntimeHost.APP_PROCESS,
                "com.example:remote",
                "com.example",
            ),
        )
        assertTrue(coordinator.snapshot().appProcessInstallAttempted)

        val result = coordinator.handle(
            RuntimeLifecycleEvent(
                phase = RuntimePhase.HOT_RELOADED,
                host = RuntimeHost.APP_PROCESS,
                processName = "com.example:remote",
                oldHookIds = listOf("old-app-hook"),
            ),
        )

        assertTrue(result.decisions[0] is RuntimeDecision.CleanupOldGenerationHooks)
        assertTrue(result.decisions[1] is RuntimeDecision.ResetAppProcessHooks)
        val install =
            result.decisions.filterIsInstance<RuntimeDecision.InstallAppProcess>().single()
        assertEquals("com.example", install.request.packageName)
        assertTrue(result.replayState.appProcessInstallAttempted)
    }
}
