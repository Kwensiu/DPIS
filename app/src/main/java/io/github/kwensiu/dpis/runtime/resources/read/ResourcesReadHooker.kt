package io.github.kwensiu.dpis.runtime.resources.read

import android.annotation.SuppressLint
import android.content.res.Configuration
import android.content.res.Resources
import android.os.Trace
import android.util.DisplayMetrics
import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.diagnostics.DpisLog
import io.github.kwensiu.dpis.diagnostics.RuntimeEvents
import io.github.kwensiu.dpis.diagnostics.RuntimeHotPathEvents
import io.github.kwensiu.dpis.diagnostics.device.RuntimeTransport
import io.github.kwensiu.dpis.hooks.HookRuntimePolicy
import io.github.kwensiu.dpis.hooks.ProcessRuntimeSnapshotRegistry
import io.github.kwensiu.dpis.runtime.hooks.HookBackend
import io.github.kwensiu.dpis.runtime.hooks.HookBackend.HookBuilder
import io.github.kwensiu.dpis.runtime.hooks.HookBackend.Hooker
import io.github.kwensiu.dpis.runtime.hooks.HookCapabilities
import io.github.kwensiu.dpis.runtime.hooks.HookCapabilitiesResolver
import io.github.kwensiu.dpis.hooks.ResourcesReadHookPolicy
import io.github.kwensiu.dpis.runtime.resources.AppProcessDensityProjection
import io.github.kwensiu.dpis.viewport.RelativeViewportOwnership
import io.github.kwensiu.dpis.viewport.ViewportConfigurationScope
import io.github.kwensiu.dpis.viewport.ViewportOverride
import io.github.kwensiu.dpis.viewport.VirtualDisplayOverride
import io.github.kwensiu.dpis.viewport.model.ResourceProjectionDecision
import io.github.kwensiu.dpis.viewport.model.ResourceProjectionScope
import io.github.kwensiu.dpis.runtime.resources.impl.ResourcesImplStoredMetrics
import io.github.kwensiu.dpis.viewport.state.ResourceProjectionRegistry
import io.github.kwensiu.dpis.viewport.state.ResourcesMetricsReadReuse
import io.github.kwensiu.dpis.viewport.window.WindowBoundsState
import kotlin.concurrent.Volatile

object ResourcesReadHooker {
    @Volatile
    private var hookInstalled = false

    internal fun retainPublishedDisplay(
        store: DpisConfigStore?,
        packageName: String?,
        config: Configuration,
        routeName: String,
        sourceTag: String,
        mode: String,
    ): Boolean {
        val densityBefore = config.densityDpi
        if (!RelativeViewportOwnership.retainPublishedDisplay(store, packageName, config) ||
            config.densityDpi == densityBefore
        ) {
            return false
        }
        RuntimeHotPathEvents.applied(
            packageName,
            "viewport",
            routeName,
            "source=" + sourceTag
                    + ", mode=" + mode + ", scope=display"
                    + ", widthDp=" + config.screenWidthDp + "->" + config.screenWidthDp
                    + ", heightDp=" + config.screenHeightDp + "->" + config.screenHeightDp
                    + ", smallestWidthDp=" + config.smallestScreenWidthDp
                    + "->" + config.smallestScreenWidthDp
                    + ", densityDpi=" + densityBefore + "->" + config.densityDpi,
        )
        return true
    }

    @JvmStatic
    fun resetForHotReload() {
        hookInstalled = false
        ResourcesMetricsReadReuse.clearForTest()
    }

    @Throws(ReflectiveOperationException::class)
    @JvmStatic
    fun install(
        xposed: HookBackend,
        packageName: String?,
        store: DpisConfigStore,
        viewportHandlingEnabled: Boolean
    ) {
        install(
            xposed, packageName, store, ResourcesReadHookPolicy(
                viewportHandlingEnabled,
                true,
                false
            ), HookCapabilitiesResolver.fromBackend(xposed)
        )
    }

    @Throws(ReflectiveOperationException::class)
    @JvmStatic
    fun install(
        xposed: HookBackend,
        packageName: String?,
        store: DpisConfigStore,
        viewportHandlingEnabled: Boolean = true,
        fontConfigurationOverrideEnabled: Boolean = false
    ) {
        install(
            xposed, packageName, store, ResourcesReadHookPolicy(
                viewportHandlingEnabled,
                fontConfigurationOverrideEnabled,
                false
            ), HookCapabilitiesResolver.fromBackend(xposed)
        )
    }

    @Throws(ReflectiveOperationException::class)
    @JvmStatic
    fun install(
        xposed: HookBackend,
        packageName: String?,
        store: DpisConfigStore,
        policy: ResourcesReadHookPolicy?,
        apiCapabilities: HookCapabilities
    ) {
        install(
            xposed, packageName, store, HookRuntimePolicy.fromStore(store), policy,
            apiCapabilities
        )
    }

    @JvmStatic
    @Throws(ReflectiveOperationException::class)
    fun install(
        xposed: HookBackend,
        packageName: String?,
        store: DpisConfigStore?,
        runtimePolicy: HookRuntimePolicy?,
        policy: ResourcesReadHookPolicy?,
        apiCapabilities: HookCapabilities
    ) {
        if (hookInstalled) {
            return
        }
        synchronized(ResourcesReadHooker::class.java) {
            if (hookInstalled) {
                return
            }
            val resolvedPolicy = policy ?: ResourcesReadHookPolicy.FULL
            val callbacks = ResourcesReadCallbacks(
                packageName, store, runtimePolicy, resolvedPolicy,
                AppProcessDensityProjection.freezeRoute(store, packageName, runtimePolicy),
            )
            val resourcesClass = Class.forName(
                "android.content.res.Resources", false, ClassLoader.getSystemClassLoader(),
            )

            fun register(name: String, id: String, callback: (HookBackend.Chain) -> Any?) {
                val method = resourcesClass.getDeclaredMethod(name)
                apiCapabilities.applyStableHookId<HookBuilder>(
                    xposed.hook(method).setExceptionMode(HookBackend.ExceptionMode.PROTECTIVE), id,
                ).intercept(Hooker { chain -> callback(chain) })
            }
            if (resolvedPolicy.configurationHookEnabled) {
                register(
                    "getConfiguration",
                    "resources_read_get_configuration",
                    callbacks::configuration
                )
            }
            if (resolvedPolicy.metricsHookEnabled) {
                register(
                    "getDisplayMetrics",
                    "resources_read_get_display_metrics",
                    callbacks::metrics
                )
            }
            register("getSystem", "resources_read_get_system", callbacks::system)
            hookInstalled = true
            DpisLog.i("Resources read hook ready")
            RuntimeEvents.recordHotReload(
                packageName,
                "resources",
                "installed",
                "resources read hook ready"
            )
        }
    }

    @JvmStatic
    fun applyConfigurationOverride(
        config: Configuration?,
        packageName: String?,
        store: DpisConfigStore,
        sourceTag: String
    ) {
        applyConfigurationOverride(null, config, packageName, store, sourceTag)
    }

    @JvmStatic
    fun applyConfigurationOverride(
        resourceScope: Any?,
        config: Configuration?,
        packageName: String?,
        store: DpisConfigStore,
        sourceTag: String
    ) {
        applyConfigurationOverride(
            resourceScope,
            config,
            packageName,
            store,
            sourceTag,
            null,
            true,
            true,
            HookRuntimePolicy.fromStore(store)
        )
    }

    @JvmStatic
    fun applyConfigurationOverrideForTest(
        resourceScope: Any?,
        config: Configuration?,
        packageName: String?,
        store: DpisConfigStore,
        sourceTag: String,
        windowScoped: Boolean
    ) {
        applyConfigurationOverride(
            resourceScope,
            config,
            packageName,
            store,
            sourceTag,
            windowScoped,
            true,
            true,
            HookRuntimePolicy.fromStore(store),
            true,
        )
    }

    @JvmStatic
    @JvmOverloads
    fun applyConfigurationOverrideForTest(
        resourceScope: Any?,
        config: Configuration?,
        packageName: String?,
        store: DpisConfigStore?,
        sourceTag: String,
        windowScoped: Boolean,
        viewportHandlingEnabled: Boolean,
        fontConfigurationOverrideEnabled: Boolean = true,
        policy: HookRuntimePolicy? = HookRuntimePolicy.fromStore(store)
    ) {
        applyConfigurationOverride(
            resourceScope,
            config,
            packageName,
            store,
            sourceTag,
            windowScoped,
            viewportHandlingEnabled,
            fontConfigurationOverrideEnabled,
            policy,
            true,
        )
    }

    internal fun applyConfigurationOverride(
        resourceScope: Any?,
        config: Configuration?,
        packageName: String?,
        store: DpisConfigStore?,
        sourceTag: String,
        windowScopedOverride: Boolean?,
        viewportHandlingEnabled: Boolean = true,
        fontConfigurationOverrideEnabled: Boolean = true,
        policy: HookRuntimePolicy? = HookRuntimePolicy.fromStore(store),
        allowDisplayDerivationForTest: Boolean = false,
    ) {
        ResourcesConfigurationRead.apply(
            resourceScope,
            config,
            packageName,
            store,
            sourceTag,
            windowScopedOverride,
            viewportHandlingEnabled,
            fontConfigurationOverrideEnabled,
            policy,
            allowDisplayDerivationForTest,
        )
    }

    @JvmStatic
    fun applyMetricsOverride(
        metrics: DisplayMetrics?,
        config: Configuration?,
        packageName: String?
    ) {
        applyMetricsOverride(null, metrics, config, packageName)
    }

    @JvmStatic
    @JvmOverloads
    fun applyMetricsOverride(
        resourceScope: Any?,
        metrics: DisplayMetrics?,
        config: Configuration?,
        packageName: String?,
        store: DpisConfigStore? = null
    ) {
        applyMetricsOverride(
            resourceScope, metrics, config, packageName,
            windowScoped = null, store, true, false
        )
    }

    internal fun applyMetricsOverride(
        resourceScope: Any?,
        metrics: DisplayMetrics?,
        config: Configuration?,
        packageName: String?,
        store: DpisConfigStore?,
        viewportHandlingEnabled: Boolean,
        metricsTargetFontOverrideEnabled: Boolean,
        policy: HookRuntimePolicy? = null,
        viewportScope: String? = null,
    ) {
        applyMetricsOverride(
            resourceScope, metrics, config, packageName,
            windowScoped = null, store, viewportHandlingEnabled,
            metricsTargetFontOverrideEnabled, policy, viewportScope
        )
    }

    internal fun shouldUseFontOnlyMetricsPath(
        viewportReadHandlingEnabled: Boolean,
        metricsTargetFontOverrideEnabled: Boolean,
    ): Boolean = !viewportReadHandlingEnabled && metricsTargetFontOverrideEnabled

    /**
     * Reuses an exact compat DISPLAY projection without repeating the resolver.
     *
     * WHY. QQ can call getDisplayMetrics thousands of times per second; once both
     * the configuration and metrics exactly match the published result, another
     * write has no effect and only adds callback work.
     * WHAT. This validates density, dimensions, font scale, and pixel geometry.
     * WHEN TO OVERTURN. Remove this guard if display reads become necessary to
     * repair a value while every compared field already matches the projection.
     */
    // Settled reuse compares the actual framework metric field to preserve emulation.
    @Suppress("DEPRECATION")
    internal fun canSkipSettledDisplayMetricsRead(
        metrics: DisplayMetrics,
        config: Configuration,
        target: ViewportOverride.Result,
        display: VirtualDisplayOverride.Result,
    ): Boolean {
        if (target.densityDpi <= 0 ||
            target.widthDp <= 0 ||
            target.heightDp <= 0 ||
            target.smallestWidthDp <= 0 ||
            display.densityDpi != target.densityDpi ||
            display.widthPx <= 0 ||
            display.heightPx <= 0
        ) {
            return false
        }
        if (config.densityDpi != target.densityDpi ||
            config.screenWidthDp != target.widthDp ||
            config.screenHeightDp != target.heightDp ||
            config.smallestScreenWidthDp != target.smallestWidthDp
        ) {
            return false
        }
        val density = target.densityDpi / 160f
        val fontScale = config.fontScale.takeIf { it > 0f } ?: 1f
        val expectedScaledDensity = density * fontScale
        return metrics.densityDpi == target.densityDpi &&
                kotlin.math.abs(metrics.density - density) <= 0.001f &&
                kotlin.math.abs(metrics.scaledDensity - expectedScaledDensity) <= 0.001f &&
                metrics.widthPixels == display.widthPx &&
                metrics.heightPixels == display.heightPx
    }

    @JvmStatic
    fun applyMetricsOverrideForTest(
        resourceScope: Any?,
        metrics: DisplayMetrics?,
        config: Configuration?,
        packageName: String?,
        windowScoped: Boolean
    ) {
        applyMetricsOverride(resourceScope, metrics, config, packageName, windowScoped)
    }

    @JvmStatic
    fun applyMetricsOverrideForTest(
        resourceScope: Any?,
        metrics: DisplayMetrics?,
        config: Configuration?,
        packageName: String?,
        windowScoped: Boolean,
        store: DpisConfigStore?
    ) {
        applyMetricsOverride(
            resourceScope,
            metrics,
            config,
            packageName,
            windowScoped,
            store,
            true,
            false
        )
    }

    @JvmStatic
    fun applyMetricsOverrideForTest(
        resourceScope: Any?,
        metrics: DisplayMetrics?,
        config: Configuration?,
        packageName: String?,
        windowScoped: Boolean,
        store: DpisConfigStore?,
        viewportHandlingEnabled: Boolean
    ) {
        applyMetricsOverride(
            resourceScope,
            metrics,
            config,
            packageName,
            windowScoped,
            store,
            viewportHandlingEnabled,
            false
        )
    }

    @JvmStatic
    fun applyMetricsOverrideForTest(
        resourceScope: Any?,
        metrics: DisplayMetrics?,
        config: Configuration?,
        packageName: String?,
        windowScoped: Boolean,
        store: DpisConfigStore?,
        viewportHandlingEnabled: Boolean,
        metricsTargetFontOverrideEnabled: Boolean
    ) {
        applyMetricsOverride(
            resourceScope,
            metrics,
            config,
            packageName,
            windowScoped,
            store,
            viewportHandlingEnabled,
            metricsTargetFontOverrideEnabled
        )
    }

    @SuppressLint("UnclosedTrace") // Android Lint does not model this begin/end pair guarded by finally.
    internal fun applyMetricsOverride(
        resourceScope: Any?,
        metrics: DisplayMetrics?,
        config: Configuration?,
        packageName: String?,
        windowScoped: Boolean?,
        store: DpisConfigStore? = null,
        viewportHandlingEnabled: Boolean = true,
        metricsTargetFontOverrideEnabled: Boolean = false,
        policy: HookRuntimePolicy? = null,
        viewportScope: String? = null,
    ) {
        val captureActive = RuntimeTransport.isCaptureActive
        val resolvedWindowScoped = windowScoped ?: isWindowScopedForMetrics(
            packageName, config, viewportHandlingEnabled, captureActive,
        )
        val perfettoSection = ResourcesReadDiagnostics.shouldBeginPerfettoRouteSection(captureActive)
        var sectionStarted = false
        try {
            if (perfettoSection) {
                Trace.beginSection("DPIS.ResourcesRead.slow")
                sectionStarted = true
            }
            ResourcesReadFallback.apply(
                resourceScope,
                metrics,
                config,
                packageName,
                resolvedWindowScoped,
                store,
                viewportHandlingEnabled,
                metricsTargetFontOverrideEnabled,
                policy,
                viewportScope,
            )
        } finally {
            if (sectionStarted) {
                Trace.endSection()
            }
        }
    }

    internal fun isWindowScopedForMetrics(
        packageName: String?,
        config: Configuration?,
        viewportHandlingEnabled: Boolean,
        captureActive: Boolean,
    ): Boolean {
        if (!viewportHandlingEnabled) {
            // Preserve window_scope miss counters during capture without looking up app bounds.
            if (captureActive) ViewportConfigurationScope.resolveKind(config)
            return false
        }
        return ViewportConfigurationScope.isWindowScoped(config)
                || WindowBoundsState.isWindowScopedForConfiguration(packageName, config)
    }

    internal fun projectionDecisionFor(
        resources: Resources?,
        packageName: String?,
    ): ResourceProjectionDecision? {
        if (resources == null || packageName.isNullOrBlank()) return null
        val generation = ProcessRuntimeSnapshotRegistry.forPackage(packageName)?.generation
            ?: return null
        return ResourceProjectionRegistry.decisionForResource(
            resources,
            ResourcesImplStoredMetrics.implementationOf(resources),
            packageName,
            generation,
        )
            ?.takeIf { it.scope != ResourceProjectionScope.UNKNOWN }
    }

    internal fun recordMetricsSkip(packageName: String?, reason: String?, detail: String?) =
        ResourcesReadDiagnostics.recordMetricsSkip(packageName, reason, detail)

    internal fun recordConfigurationSkip(packageName: String?, reason: String, detail: String) =
        ResourcesReadDiagnostics.recordConfigurationSkip(packageName, reason, detail)

    @JvmStatic
    fun resetHotPathSamplerForTest() = ResourcesReadDiagnostics.resetHotPathSamplerForTest()

    @JvmStatic
    fun recordReusedDisplayMetricsSkip(packageName: String?) =
        ResourcesReadDiagnostics.recordReusedDisplayMetricsSkip(packageName)

    internal fun recordDecisionProbe(path: String, decision: ResourceProjectionDecision?) =
        ResourcesReadDiagnostics.recordDecisionProbe(path, decision)

    internal fun logIfChanged(key: String?, message: String) =
        ResourcesReadDiagnostics.logIfChanged(key, message)

    internal fun describeConfiguration(config: Configuration?) =
        ResourcesReadDiagnostics.describeConfiguration(config)

    internal fun describeViewportResult(result: ViewportOverride.Result?) =
        ResourcesReadDiagnostics.describeViewportResult(result)

    internal fun describeNullable(value: Int?) = ResourcesReadDiagnostics.describeNullable(value)
}
