package com.dpis.module.runtime.delivery

import android.content.SharedPreferences
import com.dpis.module.appconfig.WechatDpiConfig
import com.dpis.module.config.DpisConfigStore
import com.dpis.module.diagnostics.DpisLog
import com.dpis.module.fonts.hookdomain.PropertyCommands
import com.dpis.module.quirks.WechatDpiPropertySyncer
import com.dpis.module.runtime.font.FontRuntimePropertySyncer
import com.dpis.module.viewport.ViewportPropertySyncer

/** Owner-local retry state, separate from the portable configuration archive. */
internal class PendingRuntimePropertyClears(private val preferences: SharedPreferences) {
    fun record(ownerUserId: Int, packages: Set<String>) {
        synchronized(lock) {
            val key = keyForOwner(ownerUserId)
            save(key, load(key) + packages)
        }
    }

    fun retry(store: DpisConfigStore, rootAvailable: Boolean, runCommand: (String) -> Boolean) {
        if (!rootAvailable) return
        val owner = store.packageConfigOwnerUserId()
        val key = keyForOwner(owner)
        val candidates = synchronized(lock) { load(key).toList() }
        for (packageName in candidates) {
            synchronized(lock) {
                val pending = load(key)
                if (packageName in pending &&
                    (packageName in store.getConfiguredPackages() ||
                        runCommand(buildClearCommand(packageName, owner)))
                ) {
                    save(key, pending - packageName)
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

    private fun buildClearCommand(packageName: String, ownerUserId: Int): String = buildString {
        // The builders emit straight-line writes; do not let a later success mask a failure.
        append("set -e; ")
        append(ViewportPropertySyncer.buildClearCommand(packageName, ownerUserId))
        append("; ")
        append(FontRuntimePropertySyncer.buildClearTargetCommand(packageName, ownerUserId))
        append("; ")
        append(PropertyCommands.buildClear(packageName, ownerUserId))
        if (WechatDpiConfig.appliesTo(packageName)) {
            append("; ")
            append(WechatDpiPropertySyncer.buildClearCommand(packageName, ownerUserId))
        }
    }

    private companion object {
        val lock = Any()
    }
}
