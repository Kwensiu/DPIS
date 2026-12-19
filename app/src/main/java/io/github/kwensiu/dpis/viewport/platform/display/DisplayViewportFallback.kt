package io.github.kwensiu.dpis.viewport.platform.display


import android.util.DisplayMetrics
import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.hooks.ProcessRuntimeSnapshotRegistry
import io.github.kwensiu.dpis.runtime.probe.RuntimeClock
import io.github.kwensiu.dpis.runtime.resources.AppProcessDensityProjection
import io.github.kwensiu.dpis.viewport.ViewportPropertyBridge
import io.github.kwensiu.dpis.viewport.ViewportRuntimeMarkerBridge
import io.github.kwensiu.dpis.viewport.ViewportTargetSpec
import io.github.kwensiu.dpis.viewport.VirtualDisplayOverride
import io.github.kwensiu.dpis.viewport.state.VirtualDisplayState
import java.lang.reflect.Method
import java.util.concurrent.ConcurrentHashMap
import kotlin.concurrent.Volatile
import kotlin.math.max
import kotlin.math.min

internal object DisplayViewportFallback {
    @Volatile
    private var currentPackageNameMethod: Method? = null

    @Volatile
    private var currentPackageNameUnavailable = false
    private val RUNTIME_FALLBACK_OVERRIDES = ConcurrentHashMap<String, RuntimeFallbackOverride>()

    fun resetForHotReload() {
        currentPackageNameMethod = null
        currentPackageNameUnavailable = false
        RUNTIME_FALLBACK_OVERRIDES.clear()
    }

    fun rememberFallback(
        packageName: String,
        targetSpec: ViewportTargetSpec,
        result: VirtualDisplayOverride.Result
    ) {
        RUNTIME_FALLBACK_OVERRIDES[packageName] = RuntimeFallbackOverride(targetSpec, result)
    }

    fun shouldApplyOverrideForPackage(
        packageName: String?,
        currentPackageName: String? = resolveCurrentPackageName()
    ): Boolean {
        if (packageName == null || packageName.isBlank()) {
            return false
        }
        if (currentPackageName == null || currentPackageName.isBlank()) {
            return false
        }
        return packageName == currentPackageName
    }

    fun resolvePackageScopedOverrideForTest(
        packageName: String?,
        store: DpisConfigStore?
    ): VirtualDisplayOverride.Result? {
        return resolvePackageScopedOverride(packageName, store)
    }

    fun derivePackageScopedOverride(
        packageName: String?, store: DpisConfigStore?, metrics: DisplayMetrics?
    ): VirtualDisplayOverride.Result? {
        if (packageName == null || store == null || metrics == null || metrics.widthPixels <= 0 || metrics.heightPixels <= 0 || metrics.densityDpi <= 0) {
            return null
        }
        var targetSpec = ViewportPropertyBridge.readTargetSpec(packageName)
        if (!targetSpec.isEnabled) {
            targetSpec = store.getTargetViewportSpec(packageName)
        }
        if (!targetSpec.isEnabled) {
            return null
        }
        if (targetSpec.isRelativeScale) {
            val snapshot = ProcessRuntimeSnapshotRegistry.forPackage(packageName) ?: return null
            val routeGeneration = snapshot.generation
            val current = VirtualDisplayState.findDisplayRecordForTarget(
                packageName, targetSpec, true, routeGeneration,
            )?.virtualDisplayResult
            val targetSmallestWidthDp = AppProcessDensityProjection.targetSmallestWidthDpFor(
                packageName, routeGeneration
            )
            if (current != null &&
                targetSmallestWidthDp != null &&
                current.smallestWidthDp == targetSmallestWidthDp &&
                ((current.widthPx == metrics.widthPixels && current.heightPx == metrics.heightPixels) ||
                        (current.densityDpi > 0 && current.densityDpi == metrics.densityDpi))
            ) {
                return current
            }
        }
        val sourceSmallestDp = max(
            1, Math.round(
                min(
                    metrics.widthPixels, metrics.heightPixels
                ) * 160f / metrics.densityDpi
            )
        )
        val targetSmallestDp = if (targetSpec.isAbsoluteDp)
            targetSpec.absoluteWidthDp()
        else max(
            1, Math.round(
                sourceSmallestDp
                        * targetSpec.scaleMilliPercent() / 100000f
            )
        )
        val targetDensityDpi = max(
            1, Math.round(
                min(metrics.widthPixels, metrics.heightPixels) * 160f / targetSmallestDp
            )
        )
        return VirtualDisplayOverride.Result(
            max(1, Math.round(metrics.widthPixels * 160f / targetDensityDpi)),
            max(1, Math.round(metrics.heightPixels * 160f / targetDensityDpi)),
            targetSmallestDp, targetDensityDpi,
            metrics.widthPixels, metrics.heightPixels
        )
    }

    fun resolvePackageScopedOverride(
        packageName: String?,
        store: DpisConfigStore?
    ): VirtualDisplayOverride.Result? {
        if (packageName == null || packageName.isBlank() || store == null) {
            return null
        }
        val targetSpec = store.getTargetViewportSpec(packageName)
        if (!targetSpec.isEnabled) {
            return null
        }
        val marker = ViewportRuntimeMarkerBridge.read(
            packageName,
            targetSpec.fingerprint(),
            RuntimeClock.crossProcessMarkerMillis(),
        )
        val markerRecord = marker.record
        val snapshot = ProcessRuntimeSnapshotRegistry.forPackage(packageName) ?: return null
        val routeGeneration = snapshot.generation
        val currentResult = VirtualDisplayState.findDisplayRecordForTarget(
            packageName, targetSpec, true, routeGeneration,
        )?.virtualDisplayResult
        if (marker.hit
            && markerRecord != null
            && markerRecord.resultWidthDp > 0
            && markerRecord.resultHeightDp > 0
            && markerRecord.resultSmallestWidthDp > 0
            && markerRecord.resultDensityDpi > 0
            && currentResult != null
            && currentResult.widthPx > 0
            && currentResult.heightPx > 0
        ) {
            return VirtualDisplayOverride.Result(
                markerRecord.resultWidthDp,
                markerRecord.resultHeightDp,
                markerRecord.resultSmallestWidthDp,
                markerRecord.resultDensityDpi,
                currentResult.widthPx,
                currentResult.heightPx,
            )
        }
        val record = VirtualDisplayState.findDisplayRecordForTarget(
            packageName, targetSpec, true, routeGeneration,
        )
        return record?.virtualDisplayResult
    }

    fun resolveCachedFallback(
        packageName: String?,
        store: DpisConfigStore?
    ): VirtualDisplayOverride.Result? {
        if (packageName == null || store == null) {
            if (packageName != null) {
                RUNTIME_FALLBACK_OVERRIDES.remove(packageName)
            }
            return null
        }
        val targetSpec = store.getTargetViewportSpec(packageName)
        val cached = RUNTIME_FALLBACK_OVERRIDES.get(packageName)
        if (!targetSpec.isEnabled || cached == null || targetSpec != cached.targetSpec) {
            RUNTIME_FALLBACK_OVERRIDES.remove(packageName)
            return null
        }
        return cached.result
    }

    /** Explicit compat, and auto with the system hook off, leave Display unchanged. */
    // ActivityThread provides the executing target package; this hook has no public equivalent.
    @Suppress("PrivateApi", "DiscouragedPrivateApi")
    fun resolveCurrentPackageName(): String? {
        try {
            var method = currentPackageNameMethod
            if (method == null) {
                if (currentPackageNameUnavailable) {
                    return null
                }
                synchronized(DisplayHookInstaller::class.java) {
                    method = currentPackageNameMethod
                    if (method == null && !currentPackageNameUnavailable) {
                        method = Class.forName("android.app.ActivityThread")
                            .getDeclaredMethod("currentPackageName")
                        currentPackageNameMethod = method
                    }
                }
            }
            if (method == null) {
                return null
            }
            val value = method.invoke(null)
            return if (value is String) value else null
        } catch (ignored: Throwable) {
            currentPackageNameUnavailable = true
            return null
        }
    }

    private class RuntimeFallbackOverride(
        val targetSpec: ViewportTargetSpec?,
        val result: VirtualDisplayOverride.Result?
    )
}
