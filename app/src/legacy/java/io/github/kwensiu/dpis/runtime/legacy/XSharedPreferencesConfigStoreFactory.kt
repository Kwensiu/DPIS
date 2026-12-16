package io.github.kwensiu.dpis.runtime.legacy

import android.content.SharedPreferences
import android.os.Process
import io.github.kwensiu.dpis.BuildConfig
import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.config.RuntimePropertyConfigPreferences
import io.github.kwensiu.dpis.fonts.library.store.LibraryStore
import io.github.kwensiu.dpis.runtime.XSharedPreferencesAdapter
import io.github.kwensiu.dpis.runtime.systemserver.PackageUidResolver

/** Legacy-only owner of the classic Xposed preference compatibility boundary. */
object XSharedPreferencesConfigStoreFactory {
    fun createFontLibrary(): LibraryStore = LibraryStore(legacyPreferences(), null)

    fun create(): DpisConfigStore = DpisConfigStore(legacyPreferences(), currentUserId())

    fun createSystemServer(): DpisConfigStore = create()

    fun create(packageName: String?): DpisConfigStore =
        create(packageName, RuntimePropertyConfigPreferences.AutoViewportRuntimeRoute.NONE)

    fun createMainProcess(packageName: String?): DpisConfigStore =
        create(packageName, RuntimePropertyConfigPreferences.AutoViewportRuntimeRoute.ANY_ENABLED_TARGET)

    private fun create(
        packageName: String?,
        route: RuntimePropertyConfigPreferences.AutoViewportRuntimeRoute,
    ): DpisConfigStore {
        val legacy = legacyPreferences()
        val ownerUserId = currentUserId()
        if (packageName.isNullOrBlank()) return DpisConfigStore(legacy, ownerUserId)
        val runtimePreferences = RuntimePropertyConfigPreferences(packageName, route, ownerUserId)
        return DpisConfigStore(runtimePreferences, legacy, null, runtimePreferences, ownerUserId)
    }

    private fun currentUserId(): Int =
        checkNotNull(PackageUidResolver.userIdFromUid(Process.myUid())) {
            "Cannot resolve Legacy runtime archive owner"
    }

    private fun legacyPreferences(): SharedPreferences =
        XSharedPreferencesAdapter(BuildConfig.APPLICATION_ID, DpisConfigStore.GROUP)
}
