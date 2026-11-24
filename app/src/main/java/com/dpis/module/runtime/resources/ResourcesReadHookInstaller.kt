package com.dpis.module.runtime.resources


import android.content.res.Configuration
import android.content.res.Resources
import android.os.Process
import android.os.SystemClock
import android.os.Trace
import android.util.DisplayMetrics
import com.dpis.module.BuildConfig
import com.dpis.module.config.DpisConfigStore
import com.dpis.module.diagnostics.DpisLog
import com.dpis.module.diagnostics.RuntimeBridgeEvents
import com.dpis.module.diagnostics.RuntimeEvents
import com.dpis.module.diagnostics.RuntimeHotPathEvents
import com.dpis.module.diagnostics.device.RuntimeTransport
import com.dpis.module.hooks.HookRuntimePolicy
import com.dpis.module.hooks.RuntimeOwner
import com.dpis.module.hooks.ProcessRuntimeSnapshotRegistry
import com.dpis.module.runtime.font.FontScaleOverride
import com.dpis.module.runtime.font.ResourcesFontScheduler
import com.dpis.module.runtime.hookapi.ModernApiCapabilities
import com.dpis.module.runtime.hookapi.ModernApiCapabilitiesResolver
import com.dpis.module.runtime.probe.RuntimeHotPathEvidenceSampler
import com.dpis.module.viewport.AppProcessDensityProjection
import com.dpis.module.viewport.RelativeViewportOwnership
import com.dpis.module.viewport.ResourcesConfigurationReadReuse
import com.dpis.module.viewport.ResourcesMetricsReadReuse
import com.dpis.module.viewport.ViewportApplyMode
import com.dpis.module.viewport.ViewportConfigurationScope
import com.dpis.module.viewport.ViewportOverride
import com.dpis.module.viewport.ViewportSourceSnapshot
import com.dpis.module.viewport.VirtualDisplayOverride
import com.dpis.module.viewport.VirtualDisplayState
import com.dpis.module.viewport.runtime.ResourceProjectionDecision
import com.dpis.module.viewport.runtime.ResourceProjectionRegistry
import com.dpis.module.viewport.runtime.ResourceProjectionScope
import com.dpis.module.viewport.window.WindowBoundsState
import com.dpis.module.viewport.window.WindowScopeKind
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedInterface.HookBuilder
import io.github.libxposed.api.XposedInterface.Hooker
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.Volatile

object ResourcesReadHookInstaller {
    @Volatile
    private var hookInstalled = false

    @Volatile
    private var viewportReadHandlingEnabled = true

    @Volatile
    private var configurationFontOverrideEnabled = true

    @Volatile
    private var metricsTargetFontOverrideEnabled = false

    @Volatile
    private var displayViewportHandlingEnabled = true
    private val INTERNAL_UPDATE = ThreadLocal<Boolean>()
    private val LAST_MESSAGES = ConcurrentHashMap<String, String>()
    private val HOTPATH_SAMPLER = RuntimeHotPathEvidenceSampler()
    private val reusedDisplayMetricsHits = AtomicInteger()
    private val perfettoRouteSamples = AtomicInteger()
    private val diagnosticCorrelationSamples = AtomicInteger()
    private val decisionProbeCounts = Array(4) { AtomicInteger() }
    private val decisionProbeComplete = Array(4) { AtomicBoolean() }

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
        xposed: XposedInterface,
        packageName: String?,
        store: DpisConfigStore,
        viewportHandlingEnabled: Boolean
    ) {
        install(
            xposed, packageName, store, ResourcesReadHookPolicy(
                viewportHandlingEnabled,
                true,
                false
            ), ModernApiCapabilitiesResolver.fromXposed(xposed)
        )
    }

    @Throws(ReflectiveOperationException::class)
    @JvmStatic
    fun install(
        xposed: XposedInterface,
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
            ), ModernApiCapabilitiesResolver.fromXposed(xposed)
        )
    }

    @Throws(ReflectiveOperationException::class)
    @JvmStatic
    fun install(
        xposed: XposedInterface,
        packageName: String?,
        store: DpisConfigStore,
        policy: ResourcesReadHookPolicy?,
        apiCapabilities: ModernApiCapabilities
    ) {
        install(
            xposed, packageName, store, HookRuntimePolicy.fromStore(store), policy,
            apiCapabilities
        )
    }

    @JvmStatic
    @Throws(ReflectiveOperationException::class)
    fun install(
        xposed: XposedInterface,
        packageName: String?,
        store: DpisConfigStore?,
        runtimePolicy: HookRuntimePolicy?,
        policy: ResourcesReadHookPolicy?,
        apiCapabilities: ModernApiCapabilities
    ) {
        if (hookInstalled) {
            return
        }
        synchronized(ResourcesReadHookInstaller::class.java) {
            if (hookInstalled) {
                return
            }
            val resolvedPolicy = if (policy != null)
                policy
            else
                ResourcesReadHookPolicy.FULL
            viewportReadHandlingEnabled = resolvedPolicy.viewportHandlingEnabled
            configurationFontOverrideEnabled =
                resolvedPolicy.configurationFontOverrideEnabled
            metricsTargetFontOverrideEnabled =
                resolvedPolicy.metricsTargetFontOverrideEnabled
            displayViewportHandlingEnabled = resolvedPolicy.displayViewportHandlingEnabled
            val frozenRoute = AppProcessDensityProjection.freezeRoute(
                store, packageName, runtimePolicy,
            )
            val bootClassLoader = ClassLoader.getSystemClassLoader()
            val resourcesClass =
                Class.forName("android.content.res.Resources", false, bootClassLoader)

            if (resolvedPolicy.viewportHandlingEnabled) {
                val getConfigurationMethod = resourcesClass.getDeclaredMethod("getConfiguration")
            apiCapabilities.applyStableHookId<HookBuilder>(
                xposed.hook(getConfigurationMethod)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE),
                "resources_read_get_configuration"
            )
                .intercept(Hooker { chain: XposedInterface.Chain? ->
                    val result = chain!!.proceed()
                    if (result !is Configuration) {
                        return@Hooker result
                    }
                    // Skip override work when this getConfiguration call is a
                    // re-entrant read from our own getDisplayMetrics/getSystem
                    // hooks. Those paths run their own explicit overrides and
                    // want the raw system configuration as the event-gate
                    // observation baseline, so re-applying here is redundant
                    // (writes are idempotent) and avoids feeding DPIS output
                    // back in as input on a hot path.
                    if (true == INTERNAL_UPDATE.get()) {
                        return@Hooker result
                    }
                    val thisObject = chain.thisObject
                    if (viewportReadHandlingEnabled && thisObject is Resources) {
                        val decision = projectionDecisionFor(thisObject, packageName)
                        recordDecisionProbe("configuration", decision)
                        if (decision != null) {
                            decision.applyConfiguration(result)
                            if (configurationFontOverrideEnabled && packageName != null) {
                                val fontScale = FontScaleOverride.resolveForResources(
                                    thisObject, store, packageName, result.fontScale,
                                )
                                FontScaleOverride.applyToConfiguration(result, fontScale)
                            }
                            return@Hooker result
                        }
                    }
                    val resolvedScope = when (ViewportConfigurationScope.resolveKind(result)) {
                        WindowScopeKind.DISPLAY -> ViewportSourceSnapshot.SCOPE_DISPLAY
                        WindowScopeKind.WINDOW -> ViewportSourceSnapshot.SCOPE_WINDOW
                        WindowScopeKind.UNKNOWN -> ViewportSourceSnapshot.SCOPE_UNKNOWN
                    }
                    if (viewportReadHandlingEnabled &&
                        resolvedScope == ViewportSourceSnapshot.SCOPE_UNKNOWN
                    ) {
                        recordConfigurationSkip(
                            packageName,
                            "unknown_configuration_scope",
                            "source=ResourcesRead(getConfiguration), reason=unknown_configuration_scope",
                        )
                        return@Hooker result
                    }
                    if (!viewportReadHandlingEnabled && !configurationFontOverrideEnabled) {
                        return@Hooker result
                    }
                    if (viewportReadHandlingEnabled &&
                        frozenRoute?.let {
                            it.owner == RuntimeOwner.APP_PROCESS && it.mode == ViewportApplyMode.COMPAT
                        } == true &&
                        resolvedScope != ViewportSourceSnapshot.SCOPE_UNKNOWN &&
                        packageName != null &&
                        AppProcessDensityProjection.applyConfiguration(
                            result,
                            packageName,
                            store,
                            runtimePolicy,
                            resolvedScope,
                            thisObject,
                            frozenRoute,
                        )
                    ) {
                        if (configurationFontOverrideEnabled) {
                            val fontScale = FontScaleOverride.resolveForResources(
                                thisObject, store, packageName, result.fontScale,
                            )
                            FontScaleOverride.applyToConfiguration(result, fontScale)
                        }
                        return@Hooker result
                    }
                    applyConfigurationOverride(
                        if (thisObject is Resources) thisObject else null,
                        result, packageName, store,
                        "ResourcesRead(getConfiguration)",
                        null,
                        false,
                        configurationFontOverrideEnabled,
                        runtimePolicy,
                    )
                    result
                })
            }
            if (resolvedPolicy.viewportHandlingEnabled) {
                val getDisplayMetricsMethod = resourcesClass.getDeclaredMethod("getDisplayMetrics")
            apiCapabilities.applyStableHookId<HookBuilder>(
                xposed.hook(getDisplayMetricsMethod)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE),
                "resources_read_get_display_metrics"
            )
                .intercept(Hooker { chain: XposedInterface.Chain? ->
                    val result = chain!!.proceed()
                    if (result !is DisplayMetrics) {
                        return@Hooker result
                    }
                    if (true == INTERNAL_UPDATE.get()) {
                        return@Hooker result
                    }
                    val thisObject = chain.thisObject
                    if (thisObject !is Resources) {
                        return@Hooker result
                    }
                    if (viewportReadHandlingEnabled) {
                        val decision = projectionDecisionFor(thisObject, packageName)
                        recordDecisionProbe("metrics", decision)
                        if (decision != null) {
                            val fontScale = thisObject.configuration.fontScale
                            decision.applyMetrics(result, fontScale)
                            return@Hooker result
                        }
                    }
                    recordDiagnosticCorrelation(packageName, "entered")
                    recordPerfettoRouteInstant()
                    // Font system-emulation owns configuration through the
                    // ResourcesImpl/ActivityThread route. When viewport and
                    // font-metrics handling are both disabled, leave the
                    // DisplayMetrics object untouched and avoid entering the
                    // viewport resolver on every read.
                    if (!viewportReadHandlingEnabled && !metricsTargetFontOverrideEnabled) {
                        return@Hooker result
                    }
                    val resolvedScope = when (ViewportConfigurationScope.resolveKind(thisObject.configuration)) {
                        WindowScopeKind.DISPLAY -> ViewportSourceSnapshot.SCOPE_DISPLAY
                        WindowScopeKind.WINDOW -> ViewportSourceSnapshot.SCOPE_WINDOW
                        WindowScopeKind.UNKNOWN -> ViewportSourceSnapshot.SCOPE_UNKNOWN
                    }
                    if (viewportReadHandlingEnabled &&
                        !ResourcesMetricsReadReuse.isValidViewportSource(result)
                    ) {
                        recordMetricsSkip(
                            packageName,
                            "invalid_metrics_geometry",
                            "source=ResourcesRead(getDisplayMetrics), reason=invalid_metrics_geometry",
                        )
                        return@Hooker result
                    }
                    if (viewportReadHandlingEnabled && resolvedScope == ViewportSourceSnapshot.SCOPE_UNKNOWN) {
                        recordMetricsSkip(
                            packageName,
                            "unknown_metrics_scope",
                            "source=ResourcesRead(getDisplayMetrics), reason=unknown_metrics_scope",
                        )
                        return@Hooker result
                    }
                    if (viewportReadHandlingEnabled && !displayViewportHandlingEnabled &&
                        resolvedScope == ViewportSourceSnapshot.SCOPE_DISPLAY &&
                        !metricsTargetFontOverrideEnabled
                    ) {
                        return@Hooker result
                    }
                    if (viewportReadHandlingEnabled &&
                        resolvedScope == ViewportSourceSnapshot.SCOPE_DISPLAY &&
                        !metricsTargetFontOverrideEnabled &&
                        packageName != null &&
                        !ResourcesFontScheduler.hasActiveMetricsSuppression(thisObject, packageName)
                    ) {
                        val settledRoute = frozenRoute?.takeIf {
                            it.owner == RuntimeOwner.APP_PROCESS && it.mode == ViewportApplyMode.COMPAT
                        }
                        val settledTarget = settledRoute?.let { route ->
                            AppProcessDensityProjection.settledTargetFor(packageName, route.generation)
                        }
                        val publishedDisplay = settledTarget?.let {
                            VirtualDisplayState.getForPackage(packageName) ?: VirtualDisplayState.get()
                        }
                        if (settledTarget != null && publishedDisplay != null &&
                            canSkipSettledDisplayMetricsRead(
                                result, thisObject.configuration, settledTarget, publishedDisplay,
                            )
                        ) {
                            return@Hooker result
                        }
                    }
                    if (!viewportReadHandlingEnabled &&
                        metricsTargetFontOverrideEnabled &&
                        ResourcesMetricsRead.reuseCachedFontOnlyMetrics(
                            thisObject,
                            result,
                            thisObject.configuration,
                            packageName,
                            store,
                        )
                    ) {
                        recordMetricsSkip(
                            packageName,
                            "reused_stable_metrics",
                            "source=ResourcesRead(getDisplayMetrics), reason=reused_font_only_metrics",
                        )
                        return@Hooker result
                    }
                    // Font-only system emulation has no viewport decision to make. If its
                    // dedicated cache missed, apply the existing font-only projection directly
                    // instead of running the generic viewport cache and classifying the read as
                    // a source change. This preserves the same projection while removing a
                    // repeated viewport-resolution path from every metrics read.
                    if (shouldUseFontOnlyMetricsPath(
                            viewportReadHandlingEnabled,
                            metricsTargetFontOverrideEnabled,
                        )
                    ) {
                        INTERNAL_UPDATE.set(true)
                        try {
                            applyMetricsOverride(
                                thisObject,
                                result,
                                thisObject.configuration,
                                packageName,
                                store,
                                viewportReadHandlingEnabled,
                                metricsTargetFontOverrideEnabled,
                                runtimePolicy,
                            )
                        } finally {
                            INTERNAL_UPDATE.set(false)
                        }
                        return@Hooker result
                    }
                    val sourceDensityDpi = result.densityDpi
                    val sourceDensityBits = result.density.toBits()
                    val sourceScaledDensityBits = result.scaledDensity.toBits()
                    val sourceWidthPixels = result.widthPixels
                    val sourceHeightPixels = result.heightPixels
                    if (viewportReadHandlingEnabled &&
                        frozenRoute?.let {
                            it.owner == RuntimeOwner.APP_PROCESS && it.mode == ViewportApplyMode.COMPAT
                        } == true &&
                        packageName != null &&
                        AppProcessDensityProjection.applyMetrics(
                            result,
                            packageName,
                            store,
                            if (metricsTargetFontOverrideEnabled) {
                                FontScaleOverride.resolveForResources(
                                    thisObject,
                                    store,
                                    packageName,
                                    result.scaledDensity / result.density,
                                ).effective
                            } else {
                                null
                            },
                            runtimePolicy,
                            resolvedScope,
                            thisObject,
                            frozenRoute,
                        )
                    ) {
                        ResourcesMetricsReadReuse.remember(
                            thisObject,
                            result.densityDpi,
                            result.density.toBits(),
                            result.scaledDensity.toBits(),
                            result.widthPixels,
                            result.heightPixels,
                            System.nanoTime(),
                            sourceDensityDpi = sourceDensityDpi,
                            sourceDensityBits = sourceDensityBits,
                            sourceScaledDensityBits = sourceScaledDensityBits,
                            sourceWidthPx = sourceWidthPixels,
                            sourceHeightPx = sourceHeightPixels,
                            viewportScope = resolvedScope,
                        )
                        return@Hooker result
                    }
                    INTERNAL_UPDATE.set(true)
                    try {
                        applyMetricsOverride(
                            thisObject,
                            result,
                            thisObject.configuration,
                            packageName,
                            store,
                            viewportReadHandlingEnabled,
                            metricsTargetFontOverrideEnabled,
                            runtimePolicy,
                            resolvedScope,
                        )
                    } finally {
                        INTERNAL_UPDATE.set(false)
                    }
                    result
                })
            }
            val getSystemMethod = resourcesClass.getDeclaredMethod("getSystem")
            apiCapabilities.applyStableHookId<HookBuilder>(
                xposed.hook(getSystemMethod)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE),
                "resources_read_get_system"
            )
                .intercept(Hooker { chain: XposedInterface.Chain? ->
                    val result = chain!!.proceed()
                    if (result !is Resources) {
                        return@Hooker result
                    }
                    // Suppress the getConfiguration/getDisplayMetrics hooks for
                    // the internal reads below; this method applies both
                    // overrides explicitly, so without the guard each read would
                    // re-trigger the other hooks and run override work twice on
                    // a hot path.
                    val reentrant = true == INTERNAL_UPDATE.get()
                    if (!reentrant) {
                        INTERNAL_UPDATE.set(true)
                    }
                    try {
                        val config = result.configuration
                        applyConfigurationOverride(
                            result, config, packageName, store,
                            "ResourcesRead(getSystem)",
                            null,
                            // Resources.getSystem() is global system
                            // resources, not an app-scoped viewport. Applying
                            // the app ratio here feeds transformed density
                            // back into Display and compounds the scale.
                            false,
                            configurationFontOverrideEnabled,
                            runtimePolicy
                        )
                        val metrics = result.displayMetrics
                        applyMetricsOverride(
                            result,
                            metrics,
                            config,
                            packageName,
                            store,
                            false,
                            metricsTargetFontOverrideEnabled,
                            runtimePolicy,
                        )
                    } finally {
                        if (!reentrant) {
                            INTERNAL_UPDATE.set(false)
                        }
                    }
                    result
                })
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
            HookRuntimePolicy.fromStore(store)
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
            policy
        )
    }

    private fun applyConfigurationOverride(
        resourceScope: Any?,
        config: Configuration?,
        packageName: String?,
        store: DpisConfigStore?,
        sourceTag: String,
        windowScopedOverride: Boolean?,
        viewportHandlingEnabled: Boolean = true,
        fontConfigurationOverrideEnabled: Boolean = true,
        policy: HookRuntimePolicy? = HookRuntimePolicy.fromStore(store)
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
            isWindowScoped(packageName, config), store, true, false
        )
    }

    private fun applyMetricsOverride(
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
            isWindowScoped(packageName, config), store, viewportHandlingEnabled,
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

    private fun applyMetricsOverride(
        resourceScope: Any?,
        metrics: DisplayMetrics?,
        config: Configuration?,
        packageName: String?,
        windowScoped: Boolean,
        store: DpisConfigStore? = null,
        viewportHandlingEnabled: Boolean = true,
        metricsTargetFontOverrideEnabled: Boolean = false,
        policy: HookRuntimePolicy? = null,
        viewportScope: String? = null,
    ) {
        val perfettoSection = beginPerfettoRouteSection()
        try {
            ResourcesMetricsRead.apply(
                resourceScope,
                metrics,
                config,
                packageName,
                windowScoped,
                store,
                viewportHandlingEnabled,
                metricsTargetFontOverrideEnabled,
                policy,
                viewportScope,
            )
        } finally {
            if (perfettoSection) {
                Trace.endSection()
            }
        }
    }

    private fun isWindowScoped(packageName: String?, config: Configuration?): Boolean {
        return ViewportConfigurationScope.isWindowScoped(config)
                || WindowBoundsState.isWindowScopedForConfiguration(packageName, config)
    }

    internal fun recordMetricsSkip(packageName: String?, reason: String?, detail: String?) {
        if (reason == "invalid_metrics_geometry") {
            RuntimeHotPathEvents.countRoute(
                "resources_read_display_metrics_override",
                "invalid_metrics_geometry",
            )
        }
        val sample = HOTPATH_SAMPLER.sample(
            RuntimeHotPathEvidenceSampler.Key("skip", "metrics", packageName ?: "", reason ?: ""),
        ) { detail ?: "" }
        if (sample.emit) {
            RuntimeHotPathEvents.skipped(
                packageName,
                "viewport",
                "resources_read_display_metrics_override",
                sample.detail
            )
        }
    }

    internal fun recordConfigurationSkip(
        packageName: String?,
        reason: String,
        detail: String,
    ) {
        val sample = HOTPATH_SAMPLER.sample(
            RuntimeHotPathEvidenceSampler.Key("skip", "configuration", packageName ?: "", reason),
        ) { detail }
        if (sample.emit) {
            RuntimeHotPathEvents.skipped(
                packageName,
                "viewport",
                "resources_read_configuration_override",
                sample.detail,
            )
        }
    }

    @JvmStatic
    fun resetHotPathSamplerForTest() {
        HOTPATH_SAMPLER.resetForTest()
        reusedDisplayMetricsHits.set(0)
        perfettoRouteSamples.set(0)
        diagnosticCorrelationSamples.set(0)
        decisionProbeCounts.forEach { it.set(0) }
        decisionProbeComplete.forEach { it.set(false) }
        ResourcesMetricsReadReuse.clearForTest()
    }

    /**
     * Correlates the high-frequency ResourcesRead route with frame evidence
     * without adding a per-call log or transport write. LSPosed already keeps
     * these low-volume DPIS log lines in the diagnostic package.
     */
    private fun recordDiagnosticCorrelation(packageName: String?, path: String) {
        if (Process.myTid() != Process.myPid()) {
            return
        }
        val sample = diagnosticCorrelationSamples.incrementAndGet()
        if (sample % DIAGNOSTIC_CORRELATION_STRIDE != 0) {
            return
        }
        if (!RuntimeTransport.isCaptureAdvertised()) {
            return
        }
        RuntimeBridgeEvents.emitDiagnosticHotPath(
            "viewport",
            "probe",
            "resources_read_display_metrics_override",
            packageName,
            "source=ResourcesRead(getDisplayMetrics), path=$path, sample=$sample, " +
                    "elapsedRealtime=${SystemClock.elapsedRealtime()}, tid=${Process.myTid()}",
        )
    }

    /**
     * Keep route-to-frame correlation cheap: only the process main thread and
     * one in every 512 slow-path entries gets an atrace slice. This is
     * diagnostic evidence only; it does not write transport records or alter
     * the metrics decision.
     */
    private fun beginPerfettoRouteSection(): Boolean {
        if (!RuntimeTransport.isCaptureAdvertised()) {
            return false
        }
        if (Process.myTid() != Process.myPid()) {
            return false
        }
        val sample = perfettoRouteSamples.incrementAndGet()
        if (sample % PERFETTO_ROUTE_SAMPLE_STRIDE != 0) {
            return false
        }
        Trace.beginSection("DPIS.ResourcesRead.slow")
        return true
    }

    private fun recordPerfettoRouteInstant() {
        if (!RuntimeTransport.isCaptureActive || Process.myTid() != Process.myPid()) {
            return
        }
        val sample = perfettoRouteSamples.incrementAndGet()
        if (sample % PERFETTO_ROUTE_SAMPLE_STRIDE != 0) {
            return
        }
        Trace.beginSection("DPIS.ResourcesRead.call")
        Trace.endSection()
    }

    private const val DECISION_PROBE_SAMPLES_PER_OUTCOME = 2
    private const val PERFETTO_ROUTE_SAMPLE_STRIDE = 512
    private const val DIAGNOSTIC_CORRELATION_STRIDE = 2048

    @JvmStatic
    fun recordReusedDisplayMetricsSkip(packageName: String?) {
        if (!RuntimeTransport.isCaptureActive) {
            return
        }
        val hit = reusedDisplayMetricsHits.incrementAndGet()
        if (hit % RuntimeHotPathEvents.BODY_SAMPLE_STRIDE != 0) {
            return
        }
        // A reused metrics hit is already counted by recordBodySample as the
        // mutually exclusive fast path. Publish the sampled evidence without
        // incrementing the separate skipped outcome or route calls again.
        RuntimeHotPathEvents.event(
            packageName,
            "viewport",
            "resources_read_display_metrics_override",
            "skipped",
            "source=ResourcesRead(getDisplayMetrics), reason=reused_stable_metrics, hitCount=$hit",
        )
    }

    internal fun projectionDecisionFor(
        resources: Resources?,
        packageName: String?,
    ): ResourceProjectionDecision? {
        if (resources == null || packageName.isNullOrBlank()) return null
        val generation = ProcessRuntimeSnapshotRegistry.forPackage(packageName)?.generation ?: 0L
        return ResourceProjectionRegistry.decisionForResource(resources, packageName, generation)
            ?.takeIf { it.scope != ResourceProjectionScope.UNKNOWN }
    }

    internal fun recordDecisionProbe(path: String, decision: ResourceProjectionDecision?) {
        if (!BuildConfig.DEBUG) return
        val pathIndex = if (path.contains("metrics")) 2 else 0
        val outcomeIndex = if (decision == null) 0 else 1
        val sampleIndex = pathIndex + outcomeIndex
        val complete = decisionProbeComplete[sampleIndex]
        if (complete.get()) return
        val sample = decisionProbeCounts[sampleIndex].incrementAndGet()
        if (sample > DECISION_PROBE_SAMPLES_PER_OUTCOME) {
            complete.set(true)
            return
        }
        val outcome = if (decision == null) "miss" else "hit"
        DpisLog.i(
            "ResourcesRead decision probe: path=" + path +
                ", result=" + outcome +
                ", scope=" + (decision?.scope?.name ?: "none") +
                ", generation=" + (decision?.generation ?: 0L),
        )
        if (sample == DECISION_PROBE_SAMPLES_PER_OUTCOME) complete.set(true)
    }

    internal fun logIfChanged(key: String?, message: String): Boolean {
        if (key == null) {
            DpisLog.i(message)
            return true
        }
        val previous = LAST_MESSAGES.put(key, message)
        if (message != previous) {
            DpisLog.i(message)
            return true
        }
        return false
    }

    internal fun describeConfiguration(config: Configuration?): String {
        if (config == null) {
            return "null"
        }
        return ("{widthDp=" + config.screenWidthDp
                + ",heightDp=" + config.screenHeightDp
                + ",smallestWidthDp=" + config.smallestScreenWidthDp
                + ",densityDpi=" + config.densityDpi
                + ",fontScale=" + config.fontScale + "}")
    }

    internal fun describeViewportResult(result: ViewportOverride.Result?): String {
        if (result == null) {
            return "null"
        }
        return ("{widthDp=" + result.widthDp
                + ",heightDp=" + result.heightDp
                + ",smallestWidthDp=" + result.smallestWidthDp
                + ",densityDpi=" + result.densityDpi + "}")
    }

    internal fun describeNullable(value: Int?): String {
        return if (value == null) "none" else value.toString()
    }

}
