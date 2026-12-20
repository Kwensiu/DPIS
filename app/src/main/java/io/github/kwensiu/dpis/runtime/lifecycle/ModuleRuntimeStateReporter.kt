package io.github.kwensiu.dpis.runtime.lifecycle

import io.github.kwensiu.dpis.diagnostics.DpisLog

object ModuleRuntimeStateReporter {
    private const val KEY_SYSTEM_SERVER_LOADED_AT = "debug.dpis.module.system_server_loaded_at"

    @JvmStatic
    fun reportSystemServerLoaded() {
        setSystemProperty(KEY_SYSTEM_SERVER_LOADED_AT, System.currentTimeMillis().toString())
    }

    @JvmStatic
    fun getSystemServerLoadedAt(): Long {
        val value = getSystemProperty(KEY_SYSTEM_SERVER_LOADED_AT, "0")
        return value.toLongOrNull() ?: 0L
    }

    // This publishes runtime state through Android system properties; Java System properties are not equivalent.
    @Suppress("PrivateApi", "DiscouragedPrivateApi")
    private fun setSystemProperty(key: String, value: String) {
        try {
            val systemProperties = Class.forName("android.os.SystemProperties")
            val set =
                systemProperties.getDeclaredMethod("set", String::class.java, String::class.java)
            set.invoke(null, key, value)
        } catch (throwable: Throwable) {
            DpisLog.e("module runtime state report failed: key=$key", throwable)
        }
    }

    // Android has no public system-property getter for this cross-process runtime state.
    @Suppress("PrivateApi")
    private fun getSystemProperty(key: String, fallback: String): String = try {
        val systemProperties = Class.forName("android.os.SystemProperties")
        val get = systemProperties.getDeclaredMethod("get", String::class.java, String::class.java)
        get.invoke(null, key, fallback) as? String ?: fallback
    } catch (_: Throwable) {
        fallback
    }
}
