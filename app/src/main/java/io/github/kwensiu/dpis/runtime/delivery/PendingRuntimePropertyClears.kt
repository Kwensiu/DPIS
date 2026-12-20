package io.github.kwensiu.dpis.runtime.delivery

import android.content.SharedPreferences
import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.diagnostics.DpisLog

/** Owner-local retry state, separate from the portable configuration archive. */
internal class PendingRuntimePropertyClears(
    private val preferences: SharedPreferences,
    private val runtimeProperties: PackageRuntimeProperties = PackageRuntimeProperties.shared,
) {
    enum class Scope(val keyPrefix: String) {
        REMOVED_PACKAGE("packages"), // F9 records already on disk use this key.
        PACKAGE("package"),
        FONT_SCALE("font_scale"),
        TYPEFACE("typeface"),
    }

    private val inFlight = mutableMapOf<Pair<String, String>, Any>()

    fun record(ownerUserId: Int, packages: Set<String>, scope: Scope = Scope.REMOVED_PACKAGE) {
        if (packages.isEmpty()) return
        val key = keyFor(ownerUserId, scope)
        synchronized(lock) {
            // A write of the previous configuration must not acknowledge a newer save.
            packages.forEach { inFlight.remove(key to it) }
            save(key, load(key) + packages)
        }
    }

    fun retry(store: DpisConfigStore, rootAvailable: Boolean) {
        if (!rootAvailable) return
        val owner = store.packageConfigOwnerUserId()
        for (scope in Scope.entries) {
            val candidates = synchronized(lock) { load(keyFor(owner, scope)).toList() }
            for (packageName in candidates) {
                runtimeProperties.withPackageLock(owner, packageName) {
                    write(packageName, owner, scope) { runtimeProperties.writeScope(packageName, store, owner, scope) }
                }
            }
        }
    }

    // Lock order is package, then record; no record lock is held during the root call.
    fun write(packageName: String, owner: Int, scope: Scope, action: () -> Boolean): Boolean {
        val key = keyFor(owner, scope)
        val target = key to packageName
        val token = synchronized(lock) {
            if (packageName !in load(key)) return true
            Any().also { inFlight[target] = it }
        }
        var succeeded = false
        try {
            succeeded = action()
            return succeeded
        } finally {
            synchronized(lock) {
                if (inFlight[target] === token) {
                    inFlight.remove(target)
                    if (succeeded) save(key, load(key) - packageName)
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

    private fun keyFor(ownerUserId: Int, scope: Scope) = "${scope.keyPrefix}.$ownerUserId"

    private companion object {
        val lock = Any()
    }
}
