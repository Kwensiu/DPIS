package io.github.kwensiu.dpis.runtime.legacy

import android.util.Log
import io.github.kwensiu.dpis.diagnostics.DpisLog
import de.robv.android.xposed.XposedBridge

internal object XposedHookLog {
    private fun compatLog(message: String?) {
        DpisLog.i(message)
    }

    fun debug(message: String?) {
        if (!DpisLog.isLoggingEnabled()) {
            return
        }
        compatLog(message)
    }

    fun error(message: String?) {
        try {
            XposedBridge.log("DPIS " + message)
        } catch (ignored: Throwable) {
        }
        try {
            Log.e(DpisLog.TAG, message ?: "")
        } catch (ignored: Throwable) {
        }
    }

}
