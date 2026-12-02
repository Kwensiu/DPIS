package com.dpis.module.runtime.planning

import com.dpis.module.runtime.hooks.HookBackend

class RuntimeInstallLog(private val backend: HookBackend) {
    fun log(level: Int, message: String) = backend.log(level, "DPIS", message)

    fun raw(message: String) {
        android.util.Log.i("DPIS", "DPIS " + message)
    }

    fun bridge(message: String) {
        log(android.util.Log.INFO, "DPIS " + message)
        raw(message)
    }
}
