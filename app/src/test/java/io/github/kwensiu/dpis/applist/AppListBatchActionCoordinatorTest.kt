package io.github.kwensiu.dpis.applist

import io.github.kwensiu.dpis.FakePrefs
import io.github.kwensiu.dpis.applist.ui.AppListBatchActionCoordinator
import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.fonts.runtime.FontApplyMode
import io.github.kwensiu.dpis.runtime.delivery.PackageRuntimeProperties
import io.github.kwensiu.dpis.fonts.runtime.PropertyKeys
import io.github.kwensiu.dpis.viewport.ViewportApplyMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit.SECONDS

class AppListBatchActionCoordinatorTest {
    @Test
    fun scopeResultCountsAlreadyScopedAndDeniedPackagesAsSkipped() {
        val result = AppListBatchActionCoordinator.scopeResult(
            selectedPackages = listOf("already", "approved", "denied"),
            currentScope = setOf("already"),
            approvedPackages = listOf("approved"),
        )

        assertEquals(1, result.updatedCount)
        assertEquals(2, result.skippedCount)
    }

    @Test
    fun batchResetIsScopedToStoreOwnerAndStartsCleanupAfterSuccessfulClear() {
        val packageName = "com.example.app"
        val ownerStore = DpisConfigStore(FakePrefs(), 10)
        val otherOwnerStore = DpisConfigStore(FakePrefs(), 11)
        assertTrue(ownerStore.setTargetViewportWidthDp(packageName, 411))
        assertTrue(ownerStore.setTargetViewportApplyMode(packageName, ViewportApplyMode.SYSTEM))
        assertTrue(otherOwnerStore.setTargetViewportWidthDp(packageName, 460))
        assertTrue(otherOwnerStore.setTargetViewportApplyMode(packageName, ViewportApplyMode.SYSTEM))
        val commands = mutableListOf<String>()
        val operations = AppListBatchConfigOperations(
            PackageRuntimeProperties({ command ->
                commands += command
                true
            }),
        ) {}
        val syncFailures = CompletableFuture<Int>()

        assertTrue(operations.resetPackages(listOf(packageName), ownerStore, syncFailures::complete))

        assertFalse(ownerStore.hasRealPackageConfig(packageName))
        assertTrue(otherOwnerStore.hasRealPackageConfig(packageName))
        assertEquals(0, syncFailures.get(5, SECONDS))
        assertTrue(commands.any { PropertyKeys.name(packageName, 10, "vp") in it })
        assertFalse(commands.any { PropertyKeys.name(packageName, 11, "vp") in it })
    }

    @Test
    fun unreadyBatchMutationsLeaveConfigAndRuntimePublicationUntouched() {
        val packageName = "com.example.app"
        val store = DpisConfigStore(FakePrefs())
        assertTrue(store.setTargetDpisEnabled(packageName, false))
        val selected = AppListItem(
            "Example",
            packageName,
            false,
            true,
            null,
            ViewportApplyMode.OFF,
            null,
            FontApplyMode.OFF,
            false,
            false,
            false,
            null,
        )
        val host = RecordingHost(store)
        val selection = AppListSelectionController().apply {
            begin(AppListPage.CONFIGURED_APPS, packageName)
        }
        val coordinator = AppListBatchActionCoordinator(
            host,
            selection,
            { false },
            AppListBatchConfigOperations(publishRuntimeConfig = { host.runtimePublications++ }),
        )

        coordinator.setConfigsEnabled(true, listOf(selected))
        coordinator.reset(listOf(selected))

        assertFalse(store.isTargetDpisEnabled(packageName))
        assertTrue(store.hasRealPackageConfig(packageName))
        assertEquals(0, host.backgroundTasks)
        assertEquals(0, host.runtimePublications)
    }

    @Test
    fun batchTaskRechecksReadinessImmediatelyBeforeWriting() {
        val packageName = "com.example.app"
        val store = DpisConfigStore(FakePrefs())
        assertTrue(store.setTargetDpisEnabled(packageName, false))
        val selected = AppListItem(
            "Example",
            packageName,
            false,
            true,
            null,
            ViewportApplyMode.OFF,
            null,
            FontApplyMode.OFF,
            false,
            false,
            false,
            null,
        )
        var ready = true
        val host = RecordingHost(store)
        val enableCoordinator = AppListBatchActionCoordinator(
            host,
            AppListSelectionController().apply {
                begin(AppListPage.CONFIGURED_APPS, packageName)
            },
            { ready },
            AppListBatchConfigOperations(publishRuntimeConfig = { host.runtimePublications++ }),
        )
        val resetCoordinator = AppListBatchActionCoordinator(
            host,
            AppListSelectionController().apply {
                begin(AppListPage.CONFIGURED_APPS, packageName)
            },
            { ready },
            AppListBatchConfigOperations(publishRuntimeConfig = { host.runtimePublications++ }),
        )

        enableCoordinator.setConfigsEnabled(true, listOf(selected))
        resetCoordinator.reset(listOf(selected))
        assertEquals(2, host.backgroundActions.size)

        ready = false
        host.backgroundActions.forEach(Runnable::run)

        assertFalse(store.isTargetDpisEnabled(packageName))
        assertTrue(store.hasRealPackageConfig(packageName))
        assertEquals(0, host.runtimePublications)
        assertEquals(0, host.enabledStatePublications)
    }

    private class RecordingHost(
        private val store: DpisConfigStore,
    ) : AppListBatchActionCoordinator.Host {
        var backgroundTasks = 0
        var runtimePublications = 0
        var enabledStatePublications = 0
        val backgroundActions = mutableListOf<Runnable>()

        override fun configStore() = store
        override fun showToast(messageResId: Int, vararg formatArgs: Any?) = Unit
        override fun refreshApps() = Unit
        override fun publishSelection() = Unit
        override fun publishDpisEnabled(packageNames: Collection<String>, enabled: Boolean) {
            enabledStatePublications++
        }

        override fun runOnUiThread(action: Runnable) = action.run()
        override fun runInBackground(action: Runnable) {
            backgroundTasks++
            backgroundActions += action
        }
    }
}
