package com.dpis.module.runtime.delivery

import android.content.SharedPreferences
import com.dpis.module.config.DpisConfigStore
import com.dpis.module.diagnostics.DpisLog

/** Owner-local retry state, separate from the portable configuration archive. */
internal class PendingRuntimePropertyClears(
    private val preferences: SharedPreferences,
    private val runtimeProperties: PackageRuntimeProperties = PackageRuntimeProperties.shared,
) {
    fun record(ownerUserId: Int, packages: Set<String>) {
        val key = keyForOwner(ownerUserId)
        if (packages.isEmpty()) return
        synchronized(lock) { save(key, load(key) + packages) }
    }

    fun retry(store: DpisConfigStore, rootAvailable: Boolean) {
        if (!rootAvailable) return
        val owner = store.packageConfigOwnerUserId()
        val key = keyForOwner(owner)
        val candidates = synchronized(lock) { load(key).toList() }
        for (packageName in candidates) {
            runtimeProperties.withPackageLock(owner, packageName) {
                val shouldClear = synchronized(lock) {
                    val pending = load(key)
                    when (packageName) {
                        !in pending -> false
                        in store.getConfiguredPackages() -> {
                            save(key, pending - packageName)
                            false
                        }
                        else -> true
                    }
                }
                if (shouldClear && runtimeProperties.clearPackage(packageName, owner)) {
                    // This clear also covers removals recorded during the command: no package
                    // writer can repopulate the mirror until we release the package lock.
                    synchronized(lock) { save(key, load(key) - packageName) }
                }
            }
        }
    }

    private fun load(key: String): Set<String> = preferences.getStringSet(key, emptySet()).orEmpty()

    private fun save(key: String, packages: Set<String>) {
        val editor = preferences.edit()
        if (packages.isEmpty()) editor.remove(key) else editor.putStringSet(key, packages)
        if (!editor.commit()) DpisLog.w("Could not persist pending runtime property clears")
    }

    private fun keyForOwner(ownerUserId: Int) = "packages.$ownerUserId"

    private companion object {
        val lock = Any()
    }
}
