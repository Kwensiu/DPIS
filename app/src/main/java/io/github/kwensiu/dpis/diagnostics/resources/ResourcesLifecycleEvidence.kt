package io.github.kwensiu.dpis.diagnostics.resources


import android.content.res.Configuration
import android.util.DisplayMetrics
import io.github.kwensiu.dpis.diagnostics.RuntimeHotPathEvents
import io.github.kwensiu.dpis.diagnostics.device.RuntimeTransport
import io.github.kwensiu.dpis.hooks.ProcessRuntimeSnapshotRegistry
import io.github.kwensiu.dpis.viewport.ViewportOverride
import io.github.kwensiu.dpis.viewport.VirtualDisplayOverride
import io.github.kwensiu.dpis.viewport.state.VirtualDisplayState
import io.github.kwensiu.dpis.viewport.window.WindowBoundsState
import java.lang.reflect.Method
import java.util.concurrent.ConcurrentHashMap

/** Low-volume resource/window evidence for correlating configuration lifecycles. */
object ResourcesLifecycleEvidence {
    private val lastSignatures = ConcurrentHashMap<String, String>()

    @JvmStatic
    fun record(
        packageName: String?,
        source: String,
        resourceScope: Any?,
        config: Configuration?,
        metrics: DisplayMetrics?,
    ) {
        record(packageName, source, resourceScope, config, metrics, "", "")
    }

    /**
     * Records the callback input plus the route decision that was computed from
     * it. [result] is the mutation the route produced, [scope] is the resulting
     * scope label. Passing an empty [result] keeps the input-only shape used by
     * callers that only observe a read.
     */
    @JvmStatic
    @Suppress("DEPRECATION") // Capture the field observed by the legacy font route.
    fun record(
        packageName: String?,
        source: String,
        resourceScope: Any?,
        config: Configuration?,
        metrics: DisplayMetrics?,
        result: String,
        scope: String,
    ) {
        if (!RuntimeTransport.isCaptureActive || config == null) return
        val key = "$packageName|$source|${identity(resourceScope)}"
        val quickSignature = "${describeConfiguration(config)}|${metrics?.densityDpi}|${metrics?.density?.toBits()}|" +
                "${metrics?.scaledDensity?.toBits()}|${metrics?.widthPixels}|${metrics?.heightPixels}|" +
                "$result|$scope"
        if (lastSignatures[key] == quickSignature) return
        lastSignatures[key] = quickSignature
        val snapshot = ProcessRuntimeSnapshotRegistry.forPackage(packageName)
        val window = describeWindowConfiguration(config)
        val configPixels = configPixels(config)
        val activeWindow = WindowBoundsState.currentWindowBounds(packageName)
        val display = if (packageName != null && snapshot != null) {
            VirtualDisplayState.getForTarget(
                packageName,
                snapshot.viewport.targetSpec,
                null,
                snapshot.generation,
            )
        } else {
            null
        }
        val detail = "source=$source" +
                ", pid=${currentPid()}" +
                ", process=${currentProcessName()}" +
                ", activity=unknown" +
                ", taskId=unknown" +
                ", resourcesIdentity=${identity(resourceScope)}" +
                ", resourcesImplIdentity=${identity(resourceScope)}" +
                ", generation=${snapshot?.generation ?: 0}" +
                ", owner=${snapshot?.viewport?.owner ?: "unknown"}" +
                ", scope=${window.scope}" +
                ", bounds=${window.bounds}" +
                ", maxBounds=${window.maxBounds}" +
                ", windowingMode=${window.windowingMode}" +
                ", configPixels=${configPixels ?: "unknown"}" +
                ", activeWindow=${activeWindow ?: "unknown"}" +
                ", publishedDisplay=${display?.let { "${it.widthPx}x${it.heightPx}@${it.densityDpi}" } ?: "unknown"}" +
                ", metricsPixels=${metrics?.let { "${it.widthPixels}x${it.heightPixels}" } ?: "unknown"}" +
                ", pixelsAgree=${pixelsAgree(config, metrics, display)}" +
                ", insetContent=${isInsetContent(metrics, display)}" +
                ", result=${result.ifEmpty { "none" }}" +
                ", resultScope=${scope.ifEmpty { "none" }}" +
                ", configMatchesWindow=${
                    WindowBoundsState.matchesWindowConfiguration(
                        packageName,
                        config,
                    )
                }" +
                ", metricsMatchesWindow=${
                    metrics?.let {
                        WindowBoundsState.matchesWindowMetrics(
                            packageName,
                            it.widthPixels,
                            it.heightPixels,
                        )
                    } ?: false
                }" +
                ", configMatchesDisplay=${
                    configPixels?.let {
                        WindowBoundsState.matchesDisplayPixels(
                            it.width,
                            it.height,
                        )
                    } ?: false
                }" +
                ", config=${describeConfiguration(config)}" +
                ", metrics=${describeMetrics(metrics)}"
        RuntimeHotPathEvents.probe(
            packageName,
            "viewport",
            "resources_lifecycle_snapshot",
            detail,
        )
    }

    @JvmStatic
    fun clearForTest() {
        lastSignatures.clear()
    }

    private fun describeConfiguration(config: Configuration): String =
        "${config.screenWidthDp}x${config.screenHeightDp}/sw${config.smallestScreenWidthDp}@${config.densityDpi},font=${config.fontScale}"

    @Suppress("DEPRECATION") // Report the actual scaledDensity field in runtime evidence.
    private fun describeMetrics(metrics: DisplayMetrics?): String = metrics?.let {
        "${it.widthPixels}x${it.heightPixels}@${it.densityDpi},density=${it.density},scaled=${it.scaledDensity}"
    } ?: "unknown"

    private fun configPixels(config: Configuration): WindowBoundsState.PhysicalBounds? {
        if (config.densityDpi <= 0 || config.screenWidthDp <= 0 || config.screenHeightDp <= 0) {
            return null
        }
        val density = config.densityDpi / 160f
        return WindowBoundsState.PhysicalBounds(
            kotlin.math.round(config.screenWidthDp * density).toInt(),
            kotlin.math.round(config.screenHeightDp * density).toInt(),
        )
    }

    /**
     * Whether the mutated Configuration rectangle and the callback DisplayMetrics
     * rectangle describe the same pixels. This is the evidence that a
     * display-scoped mutation did or did not keep one rectangle.
     */
    private fun pixelsAgree(
        config: Configuration,
        metrics: DisplayMetrics?,
        display: VirtualDisplayOverride.Result?,
    ): Boolean {
        val fromConfig = configPixels(config) ?: return false
        val widthPx = metrics?.widthPixels ?: display?.widthPx ?: return false
        val heightPx = metrics?.heightPixels ?: display?.heightPx ?: return false
        return kotlin.math.abs(fromConfig.width - widthPx) <= 2 &&
                kotlin.math.abs(fromConfig.height - heightPx) <= 2
    }

    /**
     * Delegates to the shared [ViewportOverride.isInsetContentPixels] rule so this
     * evidence cannot disagree with the mutation branch that consumes it.
     */
    private fun isInsetContent(
        metrics: DisplayMetrics?,
        display: VirtualDisplayOverride.Result?,
    ): Boolean {
        val widthPx = metrics?.widthPixels ?: return false
        val heightPx = metrics.heightPixels
        val baseline = display ?: return false
        return ViewportOverride.isInsetContentPixels(
            widthPx,
            heightPx,
            baseline.widthPx,
            baseline.heightPx,
        )
    }

    private fun identity(value: Any?): String =
        value?.let { "0x${System.identityHashCode(it).toString(16)}" } ?: "unknown"

    private fun currentPid(): Int = try {
        android.os.Process.myPid()
    } catch (_: RuntimeException) {
        0
    }

    private fun currentProcessName(): String {
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.P) {
            return "unknown"
        }
        return try {
            android.app.Application.getProcessName()
        } catch (_: RuntimeException) {
            "unknown"
        } catch (_: LinkageError) {
            "unknown"
        }
    }

    private fun describeWindowConfiguration(config: Configuration): WindowDescription {
        return try {
            val windowConfig = config.javaClass.getMethod("getWindowConfiguration").invoke(config)
            val bounds = invokeRect(windowConfig, "getBounds")
            val maxBounds = invokeRect(windowConfig, "getMaxBounds")
            val mode = invoke(windowConfig, "getWindowingMode") as? Int
            WindowDescription(
                scope = if (bounds != null && maxBounds != null && bounds == maxBounds) "display" else "window_or_unknown",
                bounds = bounds ?: "unknown",
                maxBounds = maxBounds ?: "unknown",
                windowingMode = mode?.toString() ?: "unknown",
            )
        } catch (_: ReflectiveOperationException) {
            WindowDescription("unknown", "unknown", "unknown", "unknown")
        } catch (_: RuntimeException) {
            WindowDescription("unknown", "unknown", "unknown", "unknown")
        }
    }

    private fun invokeRect(target: Any?, methodName: String): String? =
        invoke(target, methodName)?.toString()


    private fun invoke(target: Any?, methodName: String): Any? {
        if (target == null) return null
        val method: Method = target.javaClass.getMethod(methodName)
        return method.invoke(target)
    }

    private data class WindowDescription(
        val scope: String,
        val bounds: String,
        val maxBounds: String,
        val windowingMode: String,
    )
}
