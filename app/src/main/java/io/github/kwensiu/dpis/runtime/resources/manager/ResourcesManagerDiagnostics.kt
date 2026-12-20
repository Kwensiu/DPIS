package io.github.kwensiu.dpis.runtime.resources.manager

import android.content.res.Configuration
import io.github.kwensiu.dpis.diagnostics.DpisLog
import io.github.kwensiu.dpis.diagnostics.RuntimeHotPathEvents
import io.github.kwensiu.dpis.runtime.probe.RuntimeHotPathEvidenceSampler
import io.github.kwensiu.dpis.viewport.ViewportOverride
import java.util.concurrent.ConcurrentHashMap

internal object ResourcesManagerDiagnostics {
    private val messages = ConcurrentHashMap<String, String>()
    private val sampler = RuntimeHotPathEvidenceSampler()

    fun logIfChanged(key: String?, message: String): Boolean {
        if (key == null || messages.put(key, message) != message) {
            DpisLog.i(message)
            return true
        }
        return false
    }

    fun recordViewportSkip(
        packageName: String?,
        routeName: String?,
        reason: String?,
        detail: String?,
    ) {
        val sample = sampler.sample(
            RuntimeHotPathEvidenceSampler.Key(
                "skip", packageName ?: "", routeName ?: "", reason ?: "",
            ),
        ) { detail ?: "" }
        if (sample.emit) {
            RuntimeHotPathEvents.skipped(packageName, "viewport", routeName, sample.detail)
        }
    }

    fun resetHotPathSamplerForTest() = sampler.resetForTest()

    fun describeConfiguration(config: Configuration?): String {
        if (config == null) return "null"
        return "{widthDp=" + config.screenWidthDp + ",heightDp=" + config.screenHeightDp +
                ",smallestWidthDp=" + config.smallestScreenWidthDp + ",densityDpi=" + config.densityDpi +
                ",fontScale=" + config.fontScale + "}"
    }

    fun describeViewportResult(result: ViewportOverride.Result?): String {
        if (result == null) return "null"
        return "{widthDp=" + result.widthDp + ",heightDp=" + result.heightDp +
                ",smallestWidthDp=" + result.smallestWidthDp + ",densityDpi=" + result.densityDpi + "}"
    }

    fun describeNullable(value: Int?): String = value?.toString() ?: "none"
}
