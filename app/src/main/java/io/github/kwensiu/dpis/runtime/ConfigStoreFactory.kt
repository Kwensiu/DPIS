package io.github.kwensiu.dpis.runtime

import android.content.Context
import android.os.Process
import io.github.kwensiu.dpis.BuildConfig
import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.diagnostics.DpisLog
import io.github.kwensiu.dpis.runtime.systemserver.PackageUidResolver
import io.github.libxposed.service.XposedService
import java.io.File

object ConfigStoreFactory {

    @JvmStatic
    fun createLocalModuleConfigStore(context: Context): DpisConfigStore {
        val ownerUserId = PackageUidResolver.userIdFromUid(context.applicationInfo.uid)
            ?: throw IllegalStateException("Cannot resolve module archive owner")
        val store = DpisConfigStore(
            context.getSharedPreferences(DpisConfigStore.GROUP, Context.MODE_PRIVATE),
            legacySharedPrefsFile(context),
            ownerUserId,
        )
        if (BuildConfig.FLAVOR == "legacy") {
            store.importSharedPreferencesXml(legacySharedPrefsFile(context))
        }
        return store
    }

    @JvmStatic
    fun createPackageLifecycleConfigStore(context: Context): DpisConfigStore =
        createLocalModuleConfigStore(context)


    private fun legacySharedPrefsFile(context: Context): File =
        File(
            File(context.applicationInfo.dataDir, "shared_prefs"),
            "${DpisConfigStore.GROUP}.xml",
        )

    @JvmStatic
    fun createRuntimeDeliveryModuleConfigStore(service: XposedService?): DpisConfigStore? {
        if (service == null) return null
        return try {
            val userId = PackageUidResolver.userIdFromUid(Process.myUid()) ?: return null
            service.getRemotePreferences(DpisConfigStore.GROUP).let {
                DpisConfigStore(it, userId)
            }
        } catch (_: Throwable) {
            // Remote preferences are unavailable.
            null
        }
    }

}
