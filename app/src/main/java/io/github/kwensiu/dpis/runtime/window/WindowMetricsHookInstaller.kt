package io.github.kwensiu.dpis.runtime.window


import android.graphics.Rect
import io.github.kwensiu.dpis.diagnostics.DpisLog
import io.github.kwensiu.dpis.diagnostics.RuntimeHotPathEvents
import io.github.kwensiu.dpis.hooks.ProcessRuntimeSnapshotRegistry
import io.github.kwensiu.dpis.runtime.ProcessScopedInstallGate
import io.github.kwensiu.dpis.runtime.hooks.HookBackend
import io.github.kwensiu.dpis.runtime.hooks.HookBackend.HookBuilder
import io.github.kwensiu.dpis.runtime.hooks.HookBackend.Hooker
import io.github.kwensiu.dpis.runtime.hooks.HookCapabilitiesResolver
import io.github.kwensiu.dpis.runtime.probe.RuntimeDiagnosticLogFingerprint
import io.github.kwensiu.dpis.runtime.probe.RuntimeHotPathEvidenceSampler
import io.github.kwensiu.dpis.diagnostics.viewport.ViewportConsistencyDiagnostics
import io.github.kwensiu.dpis.viewport.ViewportSourceSnapshot
import io.github.kwensiu.dpis.viewport.policy.ViewportProjectionDecision
import io.github.kwensiu.dpis.viewport.state.VirtualDisplayState
import io.github.kwensiu.dpis.viewport.window.WindowBoundsState
import java.lang.reflect.Method
import kotlin.concurrent.Volatile

object WindowMetricsHookInstaller {
    private const val ROUTE_NAME = "window_metrics_bounds_override"
    private const val HOOK_ID_WINDOW_METRICS_GET_BOUNDS = "window_metrics_get_bounds"

    @Volatile
    private var installedPid = -1

    private val HOTPATH_SAMPLER = RuntimeHotPathEvidenceSampler()

    @JvmStatic
    fun resetForHotReload() {
        installedPid = -1
    }

    @JvmStatic
    @Throws(ReflectiveOperationException::class)
    fun install(xposed: HookBackend, packageName: String?) {
        if (ProcessScopedInstallGate.isInstalledForCurrentProcess(installedPid)) {
            return
        }
        synchronized(WindowMetricsHookInstaller::class.java) {
            if (ProcessScopedInstallGate.isInstalledForCurrentProcess(installedPid)) {
                return
            }
            val bootClassLoader = ClassLoader.getSystemClassLoader()
            val windowMetricsClass = Class.forName(
                "android.view.WindowMetrics",
                false,
                bootClassLoader,
            )
            val getBoundsMethod: Method = windowMetricsClass.getDeclaredMethod("getBounds")
            // 102 can replace this hook in place; 101 just ignores the hint.
            HookCapabilitiesResolver.fromBackend(xposed).applyStableHookId<HookBuilder>(
                xposed.hook(getBoundsMethod)
                    .setExceptionMode(HookBackend.ExceptionMode.PROTECTIVE),
                HOOK_ID_WINDOW_METRICS_GET_BOUNDS,
            ).intercept(Hooker { chain: HookBackend.Chain ->
                val result = chain.proceed()
                if (result !is Rect) {
                    return@Hooker result
                }
                val snapshot = packageName?.let { ProcessRuntimeSnapshotRegistry.forPackage(it) }
                val mayInvalidateDisplay = WindowBoundsState.recordAndShouldInvalidateDisplay(
                    packageName,
                    result,
                    chain.thisObject,
                )
                val invalidatedState =
                    if (mayInvalidateDisplay && packageName != null && snapshot != null) {
                        VirtualDisplayState.invalidateIfFullscreenBoundsConflict(
                            packageName,
                            snapshot.viewport.targetSpec,
                            snapshot.generation,
                            result,
                        )
                } else {
                    null
                }
                ViewportConsistencyDiagnostics.observeWindowBounds(
                    packageName,
                    result,
                    invalidatedState,
                )
                val fingerprint = RuntimeDiagnosticLogFingerprint.field()
                recordProbeAtMostEvery(
                    packageName,
                    "source=WindowMetrics.getBounds, $fingerprint, bounds=${result.width()}x${result.height()}",
                )
                val runtimeOwner = ProcessRuntimeSnapshotRegistry.forPackage(packageName)
                    ?.viewport?.owner
                if (runtimeOwner != null) {
                    val scope = if (WindowBoundsState.matchesWindowMetrics(
                            packageName,
                            result.width(),
                            result.height(),
                        )
                    ) {
                        ViewportSourceSnapshot.SCOPE_WINDOW
                    } else {
                        ViewportSourceSnapshot.SCOPE_DISPLAY
                    }
                    val decision = ViewportProjectionDecision.resolve(runtimeOwner, scope)
                    if (!decision.allowsDisplayWindowMetricsOverride) {
                        recordSkipAtMostEvery(
                            packageName,
                            "source=WindowMetrics.getBounds, reason=projection_decision_${decision.reason}, " +
                                "owner=$runtimeOwner, scope=$scope",
                        )
                        return@Hooker result
                    }
                }
                if (!WindowFrameOverride.isEnabled()) {
                    recordSkipAtMostEvery(
                        packageName,
                        "source=WindowMetrics.getBounds, reason=window_frame_override_disabled, "
                                + "bounds=${result.width()}x${result.height()}",
                    )
                    return@Hooker result
                }
                val override = snapshot?.let {
                    VirtualDisplayState.findDisplayRecordForTarget(
                        packageName,
                        it.viewport.targetSpec,
                        true,
                        it.generation,
                    )?.virtualDisplayResult
                }
                if (override == null) {
                    recordSkipAtMostEvery(
                        packageName,
                        "source=WindowMetrics.getBounds, reason=no_virtual_display_state, "
                                + "bounds=${result.width()}x${result.height()}",
                    )
                    return@Hooker result
                }
                val newRect = Rect(
                    result.left,
                    result.top,
                    result.left + override.widthPx,
                    result.top + override.heightPx,
                )
                val sample = HOTPATH_SAMPLER.sample(
                    RuntimeHotPathEvidenceSampler.Key(
                        "applied",
                        packageName,
                        "${result.width()}x${result.height()}" +
                            "->${newRect.width()}x${newRect.height()}",
                    ),
                ) {
                    "source=WindowMetrics.getBounds, bounds=${result.width()}x${result.height()}" +
                        "->${newRect.width()}x${newRect.height()}"
                }
                if (sample.emit) {
                    val sampledDetail = sample.detail
                    DpisLog.i(
                        "WindowMetrics override: bounds=${result.width()}x${result.height()} -> " +
                                "${newRect.width()}x${newRect.height()}, $sampledDetail",
                    )
                    RuntimeHotPathEvents.applied(
                        packageName,
                        "viewport",
                        ROUTE_NAME,
                        sampledDetail,
                    )
                }
                newRect
            })
            installedPid = ProcessScopedInstallGate.currentPid()
            DpisLog.i("WindowMetrics hook ready, ${RuntimeDiagnosticLogFingerprint.field()}")
        }
    }

    @JvmStatic
    fun resetHotPathSamplerForTest() {
        HOTPATH_SAMPLER.resetForTest()
    }

    private fun recordProbeAtMostEvery(packageName: String?, detail: String) {
        val sample = HOTPATH_SAMPLER.sample(
            RuntimeHotPathEvidenceSampler.Key("probe", packageName ?: "", detail),
        ) { detail }
        if (sample.emit) {
            val sampledDetail = sample.detail
            DpisLog.i(
                "DPIS_VIEWPORT WindowMetrics callback: package=${safeValue(packageName)}, " +
                        "route=$ROUTE_NAME, $sampledDetail",
            )
            RuntimeHotPathEvents.probe(
                packageName,
                "viewport",
                ROUTE_NAME,
                sampledDetail,
            )
        }
    }

    private fun recordSkipAtMostEvery(packageName: String?, detail: String) {
        val sample = HOTPATH_SAMPLER.sample(
            RuntimeHotPathEvidenceSampler.Key("skip", packageName ?: "", detail),
        ) { detail }
        if (sample.emit) {
            val sampledDetail = sample.detail
            DpisLog.i(
                "DPIS_VIEWPORT WindowMetrics skip: package=${safeValue(packageName)}, " +
                        "route=$ROUTE_NAME, $sampledDetail",
            )
            RuntimeHotPathEvents.skipped(
                packageName,
                "viewport",
                ROUTE_NAME,
                sampledDetail,
            )
        }
    }

    private fun safeValue(value: String?): String {
        return if (value.isNullOrBlank()) "unknown" else value
    }
}
