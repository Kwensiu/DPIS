package io.github.kwensiu.dpis.runtime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RuntimeCoordinatorTest {
    @Test
    fun skippedSecondaryPackageDoesNotReplaceInstalledAppDuringReload() {
        val coordinator = RuntimeCoordinator()
        val host = RuntimeHost.APP_PROCESS
        val process = "com.example:remote"
        val loader = RuntimeClassLoaderRef(Any())
        val info = RuntimeApplicationInfoRef(Any())
        coordinator.handle(RuntimeLifecycleEvent(RuntimePhase.MODULE_LOADED, host, process))
        coordinator.reportInstallOutcome(host, RuntimeInstallOutcome.COMPLETE)
        coordinator.handle(
            RuntimeLifecycleEvent(
                RuntimePhase.PACKAGE_READY, host, process, "com.example",
                classLoader = loader, applicationInfo = info,
            ),
        )
        coordinator.handle(RuntimeLifecycleEvent(RuntimePhase.PACKAGE_LOADED, host, process, "com.library"))
        coordinator.reportInstallOutcome(host, RuntimeInstallOutcome.SKIPPED)
        coordinator.handle(
            RuntimeLifecycleEvent(
                RuntimePhase.PACKAGE_READY, host, process, "com.library",
                classLoader = RuntimeClassLoaderRef(Any()),
            ),
        )
        coordinator.reportInstallOutcome(host, RuntimeInstallOutcome.SKIPPED)

        val saved = coordinator.handle(RuntimeLifecycleEvent(RuntimePhase.HOT_RELOADING, host, process))
            .decisions.filterIsInstance<RuntimeDecision.CaptureReplayState>().single().state
        val replay = RuntimeCoordinator().handle(
            RuntimeLifecycleEvent(RuntimePhase.HOT_RELOADED, host, process, replayState = saved),
        )
        val install = replay.decisions.filterIsInstance<RuntimeDecision.InstallAppProcess>().single()
        val supplements = replay.decisions.filterIsInstance<RuntimeDecision.PackageReadySupplements>().single()
        assertEquals("com.example", install.request.packageName)
        assertEquals("com.example", supplements.request.packageName)
        assertEquals(loader, supplements.request.classLoader)
        assertEquals(info, supplements.request.applicationInfo)
    }

    @Test
    fun hostReadyAfterSkippedPackageSuppliesReplayLoaderEvenIfReinstallFails() {
        val coordinator = RuntimeCoordinator()
        val host = RuntimeHost.APP_PROCESS
        val process = "com.example:remote"
        val loader = RuntimeClassLoaderRef(Any())
        val info = RuntimeApplicationInfoRef(Any())
        coordinator.handle(RuntimeLifecycleEvent(RuntimePhase.MODULE_LOADED, host, process))
        coordinator.reportInstallOutcome(host, RuntimeInstallOutcome.COMPLETE)
        coordinator.handle(RuntimeLifecycleEvent(RuntimePhase.PACKAGE_LOADED, host, process, "com.library"))
        coordinator.reportInstallOutcome(host, RuntimeInstallOutcome.SKIPPED)

        val ready = coordinator.handle(
            RuntimeLifecycleEvent(
                RuntimePhase.PACKAGE_READY, host, process, "com.example",
                classLoader = loader, applicationInfo = info,
            ),
        )
        assertTrue(ready.decisions.any { it is RuntimeDecision.InstallAppProcess })
        coordinator.reportInstallOutcome(host, RuntimeInstallOutcome.RETRYABLE_FAILURE)
        val saved = coordinator.handle(RuntimeLifecycleEvent(RuntimePhase.HOT_RELOADING, host, process))
        val replay = RuntimeCoordinator().handle(
            RuntimeLifecycleEvent(RuntimePhase.HOT_RELOADED, host, process, replayState = saved.replayState),
        )
        val supplements = replay.decisions.filterIsInstance<RuntimeDecision.PackageReadySupplements>().single()
        assertEquals("com.example", supplements.request.packageName)
        assertEquals(loader, supplements.request.classLoader)
        assertEquals(info, supplements.request.applicationInfo)
    }

    @Test
    fun matchingPackageReadyCanCompleteReplayInfoWithoutLosingItOnLaterCallbacks() {
        val coordinator = RuntimeCoordinator()
        val host = RuntimeHost.APP_PROCESS
        val process = "com.example"
        val loader = RuntimeClassLoaderRef(Any())
        val ready = RuntimeLifecycleEvent(RuntimePhase.PACKAGE_READY, host, process, process, classLoader = loader)
        val info = RuntimeApplicationInfoRef(Any())
        coordinator.handle(ready)
        coordinator.reportInstallOutcome(host, RuntimeInstallOutcome.COMPLETE)
        coordinator.handle(ready.copy(applicationInfo = info))
        coordinator.handle(ready)

        val captured = coordinator.handle(RuntimeLifecycleEvent(RuntimePhase.HOT_RELOADING, host, process))
        assertEquals(info, captured.replayState.applicationInfo)
        assertEquals(loader, captured.replayState.packageClassLoader)
    }

    @Test
    fun failedReplacementKeepsTheLastSuccessfulLoaderUntilProcessReset() {
        val coordinator = RuntimeCoordinator()
        val host = RuntimeHost.APP_PROCESS
        val process = "shared.process"
        fun install(name: String, loader: RuntimeClassLoaderRef) {
            coordinator.handle(
                RuntimeLifecycleEvent(RuntimePhase.PACKAGE_READY, host, process, name, classLoader = loader),
            )
            coordinator.reportInstallOutcome(host, RuntimeInstallOutcome.COMPLETE)
        }
        fun capture() = coordinator.handle(RuntimeLifecycleEvent(RuntimePhase.HOT_RELOADING, host, process))
            .decisions.filterIsInstance<RuntimeDecision.CaptureReplayState>().single().state

        install("com.first", RuntimeClassLoaderRef(Any()))
        val loader = RuntimeClassLoaderRef(Any())
        install("com.second", loader)
        val replacement = capture()
        assertEquals("com.second", replacement.packageName)
        assertEquals(loader, replacement.packageClassLoader)
        coordinator.handle(
            RuntimeLifecycleEvent(
                RuntimePhase.PACKAGE_READY, host, process, "com.second",
                classLoader = RuntimeClassLoaderRef(Any()),
            ),
        )
        coordinator.reportInstallOutcome(host, RuntimeInstallOutcome.RETRYABLE_FAILURE)
        assertEquals(loader, capture().packageClassLoader)
        coordinator.reset(RuntimeResetReason.PROCESS_END)
        assertNull(capture().packageClassLoader)
    }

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
    fun packageReadyDoesNotRetryAfterCompletedInstallWithoutClassLoader() {
        val coordinator = RuntimeCoordinator()

        val early = coordinator.handle(
            RuntimeLifecycleEvent(
                phase = RuntimePhase.MODULE_LOADED,
                host = RuntimeHost.APP_PROCESS,
                processName = "com.example",
                packageName = "com.example",
            ),
        )
        assertTrue(early.decisions.any { it is RuntimeDecision.InstallAppProcess })
        coordinator.reportInstallOutcome(RuntimeHost.APP_PROCESS, RuntimeInstallOutcome.COMPLETE)

        val loader = RuntimeClassLoaderRef(Any())
        val ready = coordinator.handle(
            RuntimeLifecycleEvent(
                phase = RuntimePhase.PACKAGE_READY,
                host = RuntimeHost.APP_PROCESS,
                processName = "com.example",
                packageName = "com.example",
                classLoader = loader,
            ),
        )
        assertFalse(ready.decisions.any { it is RuntimeDecision.InstallAppProcess })

        val duplicate = coordinator.handle(
            RuntimeLifecycleEvent(
                phase = RuntimePhase.PACKAGE_READY,
                host = RuntimeHost.APP_PROCESS,
                processName = "com.example",
                packageName = "com.example",
                classLoader = loader,
            ),
        )
        assertFalse(duplicate.decisions.any { it is RuntimeDecision.InstallAppProcess })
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

    @Test
    fun differentPackageInSameProcessInvalidatesPriorAppProcessAttempt() {
        val coordinator = RuntimeCoordinator()
        coordinator.handle(
            RuntimeLifecycleEvent(
                RuntimePhase.PACKAGE_LOADED,
                RuntimeHost.APP_PROCESS,
                "com.example:remote",
                "com.example",
            ),
        )
        coordinator.reportInstallOutcome(RuntimeHost.APP_PROCESS, RuntimeInstallOutcome.COMPLETE)
        assertTrue(coordinator.snapshot().appProcessInstallAttempted)

        val nextPackage = coordinator.handle(
            RuntimeLifecycleEvent(
                RuntimePhase.PACKAGE_READY,
                RuntimeHost.APP_PROCESS,
                "com.example:remote",
                "com.other",
                classLoader = RuntimeClassLoaderRef(Any()),
            ),
        )

        val install =
            nextPackage.decisions.filterIsInstance<RuntimeDecision.InstallAppProcess>().single()
        assertEquals("com.other", install.request.packageName)
        assertEquals("com.other", coordinator.snapshot().packageName)
    }

    @Test
    fun samePackageWithDifferentClassLoaderInvalidatesPriorAppProcessAttempt() {
        val coordinator = RuntimeCoordinator()
        val firstLoader = RuntimeClassLoaderRef(Any())
        coordinator.handle(
            RuntimeLifecycleEvent(
                phase = RuntimePhase.PACKAGE_READY,
                host = RuntimeHost.APP_PROCESS,
                processName = "com.example",
                packageName = "com.example",
                classLoader = firstLoader,
            ),
        )
        coordinator.reportInstallOutcome(RuntimeHost.APP_PROCESS, RuntimeInstallOutcome.COMPLETE)

        val secondLoader = RuntimeClassLoaderRef(Any())
        val replaced = coordinator.handle(
            RuntimeLifecycleEvent(
                phase = RuntimePhase.PACKAGE_READY,
                host = RuntimeHost.APP_PROCESS,
                processName = "com.example",
                packageName = "com.example",
                classLoader = secondLoader,
            ),
        )

        val install =
            replaced.decisions.filterIsInstance<RuntimeDecision.InstallAppProcess>().single()
        assertEquals("com.example", install.request.packageName)
        assertEquals(secondLoader, coordinator.snapshot().packageClassLoader)
        assertTrue(replaced.decisions.any { it is RuntimeDecision.PackageReadySupplements })
    }

    @Test
    fun samePackageAndLoaderPackageReadyStaysSupplementOnly() {
        val coordinator = RuntimeCoordinator()
        val loader = RuntimeClassLoaderRef(Any())
        coordinator.handle(
            RuntimeLifecycleEvent(
                phase = RuntimePhase.PACKAGE_READY,
                host = RuntimeHost.APP_PROCESS,
                processName = "com.example",
                packageName = "com.example",
                classLoader = loader,
            ),
        )
        coordinator.reportInstallOutcome(RuntimeHost.APP_PROCESS, RuntimeInstallOutcome.COMPLETE)

        val supplement = coordinator.handle(
            RuntimeLifecycleEvent(
                phase = RuntimePhase.PACKAGE_READY,
                host = RuntimeHost.APP_PROCESS,
                processName = "com.example",
                packageName = "com.example",
                classLoader = loader,
            ),
        )

        assertFalse(supplement.decisions.any { it is RuntimeDecision.InstallAppProcess })
        val request =
            supplement.decisions.filterIsInstance<RuntimeDecision.PackageReadySupplements>()
                .single().request
        assertEquals(loader, request.classLoader)
        assertEquals("com.example", request.packageName)
    }
}
