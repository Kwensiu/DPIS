package io.github.kwensiu.dpis.runtime.probe

import io.github.kwensiu.dpis.BuildConfig

object DebugPackageOverride {
    @JvmStatic
    fun matches(propertyName: String?, packageName: String?): Boolean =
        matches(propertyName, packageName) { readSystemProperty(propertyName) }

    @JvmStatic
    fun matchesForTest(
        propertyName: String?,
        packageName: String?,
        propertyValue: String?,
    ): Boolean = matches(propertyName, packageName) { propertyValue }

    private fun matches(
        propertyName: String?,
        packageName: String?,
        reader: () -> String?,
    ): Boolean {
        if (!BuildConfig.DEBUG || packageName.isNullOrBlank()) {
            return false
        }
        val normalized = reader()?.trim() ?: return false
        return normalized == "*" || packageName == normalized
    }

    // Read the Android property channel specifically; the public Java property map is not equivalent.
    @Suppress("PrivateApi")
    private fun readSystemProperty(key: String?): String? {
        return try {
            val systemProperties = Class.forName("android.os.SystemProperties")
            systemProperties
                .getMethod("get", String::class.java, String::class.java)
                .invoke(null, key, "") as? String
        } catch (_: ReflectiveOperationException) {
            ""
        } catch (_: RuntimeException) {
            ""
        }
    }
}
