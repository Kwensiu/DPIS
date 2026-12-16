package io.github.kwensiu.dpis.fonts.runtime

import io.github.kwensiu.dpis.config.PackageIdentity
import java.util.Locale

/** Wire names shared by Java/Kotlin publishers and native font consumers. */
object PropertyKeys {
    fun name(packageName: String, userId: Int, field: String, persistent: Boolean = false): String {
        require(PackageIdentity.isValidPackageName(packageName)) { "packageName is invalid" }
        require(userId >= 0) { "userId must not be negative" }
        val prefix = if (persistent) "persist.debug.dpis." else "debug.dpis."
        return "$prefix$field.$userId.${String.format(Locale.US, "%08x", packageName.hashCode())}"
    }
}
