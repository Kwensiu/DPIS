package com.dpis.module.runtime.installation

import com.dpis.module.runtime.hooks.HookBackend

class RuntimeInstallLog(
    private val backend: HookBackend,
    private val writeRaw: (String) -> Unit = { android.util.Log.i("DPIS", "DPIS $it") },
) {
    fun log(level: Int, message: String) = backend.log(level, "DPIS", message)

    fun raw(message: String) = writeRaw(message)

    fun bridge(message: String) {
        log(android.util.Log.INFO, "DPIS " + message)
        raw(message)
    }
}
