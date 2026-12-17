package io.github.kwensiu.dpis.backup

import android.content.pm.PackageManager
import io.github.kwensiu.dpis.MainActivity
import io.github.kwensiu.dpis.BuildConfig
import io.github.kwensiu.dpis.DpisApplication
import io.github.kwensiu.dpis.backup.ui.ConfigBackupCoordinator
import io.github.kwensiu.dpis.backup.ui.ConfigBackupHost
import io.github.kwensiu.dpis.runtime.delivery.RuntimeConfigDelivery
import io.github.kwensiu.dpis.runtime.delivery.RuntimePropertyRecoveryCoordinator
import io.github.kwensiu.dpis.templates.QuickTemplateStore

/** Assembles backup persistence and its runtime effects for both restore entry points. */
object ConfigBackupFactory {
    fun createHost(activity: MainActivity, port: ConfigBackupHost.Port): ConfigBackupHost =
        ConfigBackupHost(activity, port) { store ->
            ConfigBackupCoordinator(
                activity.contentResolver,
                store,
                QuickTemplateStore(activity),
                onPackagesRemoved = { owner, packages ->
                    RuntimePropertyRecoveryCoordinator.clearRemovedTargets(activity, store, owner, packages)
                },
                moduleScopeSupplier = {
                    if (BuildConfig.FLAVOR != "modern") {
                        emptyList()
                    } else {
                        ModuleScopeSnapshotPolicy.normalize(readInstalledApplicationScope(activity))
                    }
                },
                publishRestoredSnapshot = {
                    RuntimeConfigDelivery.publishLocalSnapshotAfterSave()
                },
            )
        }

    private fun readInstalledApplicationScope(activity: MainActivity): List<String> = try {
        DpisApplication.xposedService?.scope.orEmpty().filter { packageName ->
            try {
                activity.packageManager.getApplicationInfo(packageName, 0)
                true
            } catch (_: PackageManager.NameNotFoundException) {
                false
            }
        }
    } catch (_: RuntimeException) {
        emptyList()
    }
}
