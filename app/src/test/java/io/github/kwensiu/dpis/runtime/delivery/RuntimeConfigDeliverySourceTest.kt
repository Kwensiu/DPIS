package io.github.kwensiu.dpis.runtime.delivery

import io.github.kwensiu.dpis.DpisApplication
import io.github.kwensiu.dpis.MainActivity
import io.github.kwensiu.dpis.SourceSmokeTestPaths

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RuntimeConfigDeliverySourceTest {
    @Test
    fun centralizesRemoteDeliveryResyncAfterRealConfigSaves() {
        val delivery =
            read("src/main/java/io/github/kwensiu/dpis/runtime/delivery/RuntimeConfigDelivery.kt")
        val runtimeLaunch = read(
            "src/main/java/io/github/kwensiu/dpis/runtime/ui/RuntimeLaunchSession.kt"
        )

        val templateWorkspace = read("src/main/java/io/github/kwensiu/dpis/templates/ui/TemplateWorkspaceCoordinator.kt")
        val templateHost = read("src/main/java/io/github/kwensiu/dpis/templates/ui/TemplateWorkspaceActivityHost.kt")
        val saveEffects = read(
            "src/main/java/io/github/kwensiu/dpis/appconfig/ui/MainWorkspaceEditorPostSaveEffects.kt",
        )
        val persister = read(
            "src/main/java/io/github/kwensiu/dpis/appconfig/editor/AppConfigEditorPersister.kt",
        )
        val fontLibrary = read("src/main/java/io/github/kwensiu/dpis/fonts/ui/FontLibrarySession.kt")
        val fontDetail = read("src/main/java/io/github/kwensiu/dpis/fonts/ui/FontDetailSession.kt")
        val fontRuntime = read("src/main/java/io/github/kwensiu/dpis/fonts/ui/FontLibraryRuntimeCoordinator.kt")
        val systemHooks = read("src/main/java/io/github/kwensiu/dpis/settings/SystemHooksToggleController.java")
        val systemSettings = read("src/main/java/io/github/kwensiu/dpis/settings/ui/SystemServerSettingsPageController.kt")
        val settingsRuntime = read("src/main/java/io/github/kwensiu/dpis/settings/SettingsRuntimeCoordinator.kt")

        assertTrue(delivery.contains("fun setLocalSnapshotReloader(reloader: Runnable?)"))
        assertTrue(delivery.contains("fun publishLocalSnapshotAfterSave()"))
        assertTrue(delivery.contains("localSnapshotReloader.run()"))
        assertTrue(
            read("src/main/java/io/github/kwensiu/dpis/DpisApplication.kt").contains(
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
        val quickConfig = read("src/main/java/io/github/kwensiu/dpis/quickconfig/QuickConfigActivity.kt")
        assertTrue(quickConfig.contains("PackageRuntimeProperties.shared.syncForLaunch(packageName, store, deadline)"))
        assertTrue(quickConfig.contains("hookConfigStore ?: return getString(R.string.process_action_sync_failed)"))
        assertTrue(templateWorkspace.contains("if (result.successCount() > 0)"))
        assertTrue(templateWorkspace.contains("host.onTemplateRuntimeConfigSaved()"))
        assertTrue(templateHost.contains("runtimeLaunchSession.onRuntimeConfigSaved()"))
        assertTrue(fontRuntime.contains("ConfigStoreFactory.createLocalModuleConfigStore(context)"))
        assertTrue(fontRuntime.contains("PackageRuntimeProperties.shared.syncTypefaceAsync"))
        assertTrue(fontRuntime.contains("PackageRuntimeProperties.shared.syncTypefacesAsync"))
        assertTrue(fontRuntime.contains("RuntimeConfigDelivery.publishLocalSnapshotAfterSave()"))
        assertTrue(occurrences(fontLibrary, "runtimeActions.publishFontLibraryChanges()") >= 3)
        assertTrue(occurrences(fontDetail, "runtimeActions.publishFontLibraryChanges()") >= 3)
        assertTrue(fontLibrary.contains("runtimeActions.createLibraryConfigStore()"))
        assertTrue(fontDetail.contains("runtimeActions.createLibraryConfigStore()"))
        assertTrue(fontDetail.contains("runtimeActions.synchronizeTypeface("))
        assertTrue(fontDetail.contains("runtimeActions.synchronizeTypefaces("))
        assertFalse(fontLibrary.contains("ConfigStoreFactory"))
        assertFalse(fontLibrary.contains("RuntimeConfigDelivery"))
        assertFalse(fontDetail.contains("ConfigStoreFactory"))
        assertFalse(fontDetail.contains("PackageRuntimeProperties"))
        assertFalse(fontDetail.contains("RuntimeConfigDelivery"))
        assertTrue(systemHooks.contains("RuntimeConfigDelivery::publishLocalSnapshotAfterSave"))
        assertTrue(settingsRuntime.contains("RuntimeConfigDelivery.publishLocalSnapshotAfterSave()"))
        assertTrue(systemSettings.contains("settingsRuntimeCoordinator.onSafeModePersisted()"))
        assertTrue(systemSettings.contains("settingsRuntimeCoordinator.onGlobalLogPersisted("))
        assertFalse(systemSettings.contains("RuntimeConfigDelivery"))
    }

    @Test
    fun packageConfigMutationEntrypointsUseReadinessBoundaries() {
        val mainWiring = read(
            "src/main/java/io/github/kwensiu/dpis/ui/MainHostWiringSession.kt",
        )
        val templateWorkspace = read(
            "src/main/java/io/github/kwensiu/dpis/templates/ui/TemplateWorkspaceCoordinator.kt",
        )
        val backupHost = read(
            "src/main/java/io/github/kwensiu/dpis/backup/ui/ConfigBackupHost.kt",
        )

        assertTrue(mainWiring.contains("DpisApplication::isXposedConfigReady"))
        assertTrue(templateWorkspace.contains("DpisApplication::isXposedConfigReady"))
        assertTrue(backupHost.contains("private fun runRestoreIfReady("))
        assertTrue(backupHost.contains("ConfigRestoreReadiness.runIfReady(DpisApplication::isXposedConfigReady, restore)"))
        assertTrue(backupHost.contains("port.allowRestoreBeforeRuntimeReady()"))
    }

    @Test
    fun serviceBindingPublishesConfigAfterTermsEvenWithoutRoot() {
        val application = read("src/main/java/io/github/kwensiu/dpis/DpisApplication.kt")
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
        val application = read("src/main/java/io/github/kwensiu/dpis/DpisApplication.kt")
        val fontCatalogMigration =
            application.indexOf("LibraryStoreFactory.createLocalFontLibraryStore(this)")
        val configStoreInitialization =
            application.indexOf("configStore = ConfigStoreFactory.createLocalModuleConfigStore(this)")

        assertTrue(fontCatalogMigration >= 0)
        assertTrue(configStoreInitialization > fontCatalogMigration)
    }

    @Test
    fun runtimeConfigFactoryDoesNotDependOnFontLibrary() {
        val factory = read("src/main/java/io/github/kwensiu/dpis/runtime/ConfigStoreFactory.kt")

        assertFalse(factory.contains("io.github.kwensiu.dpis.fonts"))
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
