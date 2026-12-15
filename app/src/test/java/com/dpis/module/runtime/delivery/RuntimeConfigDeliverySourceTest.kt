package com.dpis.module.runtime.delivery

import com.dpis.module.DpisApplication
import com.dpis.module.MainActivity
import com.dpis.module.SourceSmokeTestPaths

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RuntimeConfigDeliverySourceTest {
    @Test
    fun centralizesRemoteDeliveryResyncAfterRealConfigSaves() {
        val delivery =
            read("src/main/java/com/dpis/module/runtime/delivery/RuntimeConfigDelivery.kt")
        val mainActivity = read("src/main/java/com/dpis/module/MainActivity.kt")
        val runtimeLaunch = read(
            "src/main/java/com/dpis/module/runtime/ui/RuntimeLaunchSession.kt"
        )
        val templateWorkspace = read("src/main/java/com/dpis/module/templates/ui/TemplateWorkspaceCoordinator.kt")
        val templateHost = read("src/main/java/com/dpis/module/templates/ui/TemplateWorkspaceActivityHost.kt")
        val saveEffects = read(
            "src/main/java/com/dpis/module/appconfig/ui/MainWorkspaceEditorPostSaveEffects.kt",
        )
        val persister = read(
            "src/main/java/com/dpis/module/appconfig/editor/AppConfigEditorPersister.kt",
        )
        val fontLibrary = read("src/main/java/com/dpis/module/fonts/ui/FontLibrarySession.kt")
        val fontDetail = read("src/main/java/com/dpis/module/fonts/ui/FontDetailSession.kt")
        val systemHooks = read("src/main/java/com/dpis/module/settings/SystemHooksToggleController.java")
        val systemSettings = read("src/main/java/com/dpis/module/settings/ui/SystemServerSettingsPageController.kt")

        assertTrue(delivery.contains("fun setLocalSnapshotReloader(reloader: Runnable?)"))
        assertTrue(delivery.contains("fun publishLocalSnapshotAfterSave()"))
        assertTrue(delivery.contains("localSnapshotReloader.run()"))
        assertTrue(
            read("src/main/java/com/dpis/module/DpisApplication.kt").contains(
                "RuntimeConfigDelivery.setLocalSnapshotReloader(Runnable { reloadConfigStore() })",
        ))
        assertTrue(runtimeLaunch.contains("onRuntimeConfigSaved()"))
        assertTrue(runtimeLaunch.contains("fun onRuntimeConfigSaved()"))
        assertTrue(runtimeLaunch.contains("RuntimeConfigDelivery.publishLocalSnapshotAfterSave()"))
        assertTrue(saveEffects.contains("WechatDpiEditor.applyAfterPersist("))
        assertTrue(runtimeLaunch.contains("fun syncAfterAppConfigSave(packageName: String, onRuntimeSyncComplete: (Boolean) -> Unit)"))
        assertTrue(saveEffects.contains("runtimeLaunchSession.syncAfterAppConfigSave(item.packageName, onRuntimeSyncComplete)"))
        assertTrue(runtimeLaunch.contains("val generation = pendingRuntimePropertySync.markPending(packageName)"))
        assertTrue(occurrences(runtimeLaunch, "pendingRuntimePropertySync.markPending(packageName)") >= 2)
        assertTrue(runtimeLaunch.contains("if (synced)"))
        assertTrue(runtimeLaunch.contains("pendingRuntimePropertySync.clearPending(packageName, generation)"))
        assertTrue(runtimeLaunch.contains("fun syncPendingRuntimePropertiesForTargetLaunch(packageName: String?): String?"))
        assertTrue(runtimeLaunch.contains("pendingRuntimePropertySync.syncForLaunch(packageName, deadline, ::syncFailureMessage)"))
        assertTrue(runtimeLaunch.contains("PackageRuntimeProperties.shared.syncForLaunch(packageName, store, deadline)"))
        assertFalse(runtimeLaunch.contains("FontRuntimePropertySyncer.syncTargetForRestart(packageName, store, deadline)"))
        assertTrue(runtimeLaunch.contains("fun onRuntimeConfigSaved()"))
        assertTrue(persister.contains("saveHandler.saveResolved("))
        assertTrue(saveEffects.contains("syncHyperOsNativeProxyAfterSave(item)"))
        val quickConfig = read("src/main/java/com/dpis/module/quickconfig/QuickConfigActivity.kt")
        assertTrue(quickConfig.contains("PackageRuntimeProperties.shared.syncForLaunch(packageName, store, deadline)"))
        assertTrue(quickConfig.contains("hookConfigStore ?: return getString(R.string.process_action_sync_failed)"))
        assertTrue(templateWorkspace.contains("if (result.successCount() > 0)"))
        assertTrue(templateWorkspace.contains("host.onTemplateRuntimeConfigSaved()"))
        assertTrue(templateHost.contains("runtimeLaunchSession.onRuntimeConfigSaved()"))
        assertTrue(occurrences(fontLibrary, "RuntimeConfigDelivery.publishLocalSnapshotAfterSave()") >= 3)
        assertTrue(occurrences(fontDetail, "RuntimeConfigDelivery.publishLocalSnapshotAfterSave()") >= 3)
        assertTrue(systemHooks.contains("RuntimeConfigDelivery::publishLocalSnapshotAfterSave"))
        assertTrue(systemSettings.contains("RuntimeConfigDelivery.publishLocalSnapshotAfterSave()"))
    }

    @Test
    fun packageConfigMutationEntrypointsUseReadinessBoundaries() {
        val mainWiring = read(
            "src/main/java/com/dpis/module/ui/MainHostWiringSession.kt",
        )
        val templateWorkspace = read(
            "src/main/java/com/dpis/module/templates/ui/TemplateWorkspaceCoordinator.kt",
        )
        val backupHost = read(
            "src/main/java/com/dpis/module/backup/ui/ConfigBackupHost.kt",
        )

        assertTrue(mainWiring.contains("DpisApplication::isXposedConfigReady"))
        assertTrue(templateWorkspace.contains("DpisApplication::isXposedConfigReady"))
        assertTrue(backupHost.contains("private fun runRestoreIfReady("))
        assertTrue(backupHost.contains("ConfigRestoreReadiness.runIfReady(DpisApplication::isXposedConfigReady, restore)"))
        assertTrue(backupHost.contains("port.allowRestoreBeforeRuntimeReady()"))
        assertTrue(backupHost.contains("coordinator(store).restore(uri)"))
    }

    @Test
    fun serviceBindingPublishesConfigAfterTermsEvenWithoutRoot() {
        val application = read("src/main/java/com/dpis/module/DpisApplication.kt")
        val start = application.indexOf("override fun onServiceBind(")
        val end = application.indexOf("override fun onServiceDied(", start)
        val serviceBind = application.substring(start, end)

        assertTrue(serviceBind.contains("ConfigStoreFactory.createLocalModuleConfigStore(this)"))
        assertTrue(serviceBind.contains("configStore = localStore"))
        assertTrue(serviceBind.contains("if (hasCompletedOnboarding())"))
        assertTrue(serviceBind.contains("initializeRootRuntime(localStore)"))
        val rootRuntime = application.substringAfter("private fun initializeRootRuntime(")
        val publish = rootRuntime.indexOf("publishRuntimeConfig(store, xposedService)")
        val rootGate =
            rootRuntime.indexOf("RootAccessProbe.cachedResult().status != RootAccessProbe.Status.AVAILABLE")
        assertTrue(publish >= 0)
        assertTrue(rootGate > publish)
    }

    @Test
    fun startupMigratesFontCatalogBeforeModuleConfigInitialization() {
        val application = read("src/main/java/com/dpis/module/DpisApplication.kt")
        val fontCatalogMigration =
            application.indexOf("LibraryStoreFactory.createLocalFontLibraryStore(this)")
        val configStoreInitialization =
            application.indexOf("configStore = ConfigStoreFactory.createLocalModuleConfigStore(this)")

        assertTrue(fontCatalogMigration >= 0)
        assertTrue(configStoreInitialization > fontCatalogMigration)
    }

    @Test
    fun runtimeConfigFactoryDoesNotDependOnFontLibrary() {
        val factory = read("src/main/java/com/dpis/module/runtime/ConfigStoreFactory.kt")

        assertFalse(factory.contains("com.dpis.module.fonts"))
        assertFalse(factory.contains("FontLibrary"))
    }

    private fun occurrences(value: String, needle: String): Int {
        var count = 0
        var index = 0
        while (true) {
            index = value.indexOf(needle, index)
            if (index < 0) return count
            count++
            index += needle.length
        }
    }

    private fun read(relativePath: String): String = SourceSmokeTestPaths.read(relativePath)
}
