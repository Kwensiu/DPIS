package io.github.kwensiu.dpis.runtime.resources

import android.content.res.Configuration
import android.util.DisplayMetrics
import io.github.kwensiu.dpis.writeScaledDensity
import io.github.kwensiu.dpis.FakePrefs
import io.github.kwensiu.dpis.diagnostics.Coordinator
import io.github.kwensiu.dpis.fonts.runtime.FontApplyMode
import io.github.kwensiu.dpis.viewport.ViewportApplyMode
import io.github.kwensiu.dpis.viewport.ViewportTargetSpec

internal object ResourcesReadHookTestSupport {
    const val PACKAGE_NAME = "com.example.target"

    fun stableConfig(): Configuration {
        val config = Configuration()
        config.densityDpi = 480
        config.screenWidthDp = 360
        config.screenHeightDp = 736
        config.smallestScreenWidthDp = 360
        config.fontScale = 1.0f
        return config
    }

    fun stableMetrics(): DisplayMetrics {
        val metrics = DisplayMetrics()
        metrics.densityDpi = 480
        metrics.density = 3.0f
        metrics.writeScaledDensity(3.0f)
        metrics.widthPixels = 1080
        metrics.heightPixels = 2208
        return metrics
    }

    fun putCompatViewport(prefs: FakePrefs, widthDp: Int) {
        prefs.edit()
            .putInt("viewport.$PACKAGE_NAME.width_dp", widthDp)
            .putString("viewport.$PACKAGE_NAME.mode", ViewportApplyMode.COMPAT)
            .commit()
    }

    fun request(): Coordinator.Request {
        return Coordinator.Request(
            PACKAGE_NAME,
            "Target",
            "1",
            true,
            true,
            true,
            false,
            ViewportTargetSpec.relativeScale(90000),
            ViewportApplyMode.COMPAT,
            null,
            FontApplyMode.OFF,
            null,
            null,
            null,
        )
    }
}
