package io.github.kwensiu.dpis.runtime.resources

import android.content.res.Configuration
import android.util.DisplayMetrics
import io.github.kwensiu.dpis.FakePrefs
import io.github.kwensiu.dpis.diagnostics.Coordinator
import io.github.kwensiu.dpis.diagnostics.RuntimeBridgeEvents
import io.github.kwensiu.dpis.diagnostics.RuntimeEvents
import io.github.kwensiu.dpis.diagnostics.RuntimeHotPathEvents
import io.github.kwensiu.dpis.diagnostics.device.RuntimeTransport
import io.github.kwensiu.dpis.fonts.runtime.FontApplyMode
import io.github.kwensiu.dpis.hooks.ProcessRuntimeSnapshotRegistry
import io.github.kwensiu.dpis.root.RootAppProcessLauncher.ShellResult
import io.github.kwensiu.dpis.runtime.font.ResourcesFontScheduler
import io.github.kwensiu.dpis.viewport.ViewportApplyMode
import io.github.kwensiu.dpis.viewport.ViewportOverride
import io.github.kwensiu.dpis.viewport.ViewportTargetSpec
import io.github.kwensiu.dpis.viewport.state.ResourcesMetricsReadReuse
import io.github.kwensiu.dpis.viewport.state.SettledResourceState
import io.github.kwensiu.dpis.writeScaledDensity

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

    fun recordStoredTarget(
        targetFontPercent: Int? = null,
        fontMode: String = FontApplyMode.OFF,
    ) {
        val snapshot = ProcessRuntimeSnapshotRegistry.installLegacy(
            PACKAGE_NAME,
            ViewportTargetSpec.absoluteDp(800),
            ViewportApplyMode.COMPAT,
            targetFontPercent,
            fontMode,
            viewportEnabled = true,
            systemHooksEnabled = false,
        )
        SettledResourceState.recordSettledTarget(
            PACKAGE_NAME,
            requireNotNull(snapshot).generation,
            ViewportOverride.Result(428, 874, 428, 404),
        )
    }

    fun startDiagnosticCapture() {
        resetDiagnosticCapture()
        RuntimeTransport.start(
            PACKAGE_NAME,
            RuntimeTransport.ShellRunner { ShellResult(0, "") },
        )
    }

    fun resetDiagnosticCapture() {
        RuntimeEvents.cancel()
        RuntimeTransport.cancel { _ -> ShellResult(0, "") }
        RuntimeBridgeEvents.setBridgeSink(null)
        RuntimeTransport.flushForTest()
        RuntimeBridgeEvents.flushForTest()
        RuntimeHotPathEvents.resetForTest()
        ProcessRuntimeSnapshotRegistry.clearForTest()
        ResourcesFontScheduler.clearForTest()
        ResourcesMetricsReadReuse.clearForTest()
    }
}
