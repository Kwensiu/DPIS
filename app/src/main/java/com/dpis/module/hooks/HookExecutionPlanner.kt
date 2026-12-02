package com.dpis.module.hooks

import com.dpis.module.fonts.FontApplyMode
import com.dpis.module.fonts.hookdomain.FontHookArbitration
import com.dpis.module.fonts.hookdomain.FontHookDomainRegistry
import com.dpis.module.fonts.hookdomain.PackageFontHookDomainDefaults
import com.dpis.module.runtime.font.DebugFontOverride
import com.dpis.module.runtime.resources.ResourcesReadHookPolicy
import com.dpis.module.viewport.EffectiveModeResolver
import com.dpis.module.viewport.ViewportApplyMode
import com.dpis.module.viewport.policy.QqCompatReadRoutePolicy

object HookExecutionPlanner {
    @JvmStatic
    fun buildPlan(
        policy: HookRuntimePolicy?, viewportConfigured: Boolean, viewportMode: String?,
        fontScaleActive: Boolean, fontMode: String?, flutterSettingsFontEnabled: Boolean,
        hyperOsNativeFlutterEnabled: Boolean, debugOverride: DebugFontOverride?,
    ): HookExecutionPlan = buildPlan(
        policy, null, viewportConfigured, viewportMode, fontScaleActive, fontMode,
        flutterSettingsFontEnabled, hyperOsNativeFlutterEnabled,
        HookDomainOverride.automatic(), debugOverride,
    )

    @JvmStatic
    fun buildPlan(
        policy: HookRuntimePolicy?, packageName: String?, viewportConfigured: Boolean,
        viewportMode: String?, fontScaleActive: Boolean, fontMode: String?,
        flutterSettingsFontEnabled: Boolean, hyperOsNativeFlutterEnabled: Boolean,
        hookDomainOverride: HookDomainOverride?, debugOverride: DebugFontOverride?,
    ): HookExecutionPlan = buildPlan(
        policy, packageName, viewportConfigured, viewportMode, fontScaleActive, fontMode,
        flutterSettingsFontEnabled, hyperOsNativeFlutterEnabled, hookDomainOverride,
        debugOverride, PackageFontHookDomainDefaults.resolveExactDefaults(packageName),
    )

    @JvmStatic
    fun buildPlanWithBuiltinDomainsForTest(
        policy: HookRuntimePolicy?, packageName: String?, viewportConfigured: Boolean,
        viewportMode: String?, fontScaleActive: Boolean, fontMode: String?,
        flutterSettingsFontEnabled: Boolean, hyperOsNativeFlutterEnabled: Boolean,
        hookDomainOverride: HookDomainOverride?, debugOverride: DebugFontOverride?,
        builtinDomainsForTest: Set<String>?,
    ): HookExecutionPlan = buildPlan(
        policy, packageName, viewportConfigured, viewportMode, fontScaleActive, fontMode,
        flutterSettingsFontEnabled, hyperOsNativeFlutterEnabled, hookDomainOverride,
        debugOverride, builtinDomainsForTest,
    )

    private fun buildPlan(
        policy: HookRuntimePolicy?, packageName: String?, viewportConfigured: Boolean,
        viewportMode: String?, fontScaleActive: Boolean, fontMode: String?,
        flutterSettingsFontEnabled: Boolean, hyperOsNativeFlutterEnabled: Boolean,
        hookDomainOverride: HookDomainOverride?, debugOverride: DebugFontOverride?,
        packageBuiltinDomains: Set<String>?,
    ): HookExecutionPlan {
        val debug = debugOverride ?: DebugFontOverride.none()
        val systemHooksEnabled = policy?.systemServerHooksEnabled ?: true
        val requestedViewportMode = ViewportApplyMode.normalize(viewportMode)
        val resolvedViewportMode = if (viewportConfigured) {
            EffectiveModeResolver.resolveViewportMode(viewportMode, systemHooksEnabled)
        } else ViewportApplyMode.OFF
        val viewportEnabledBase =
            shouldInstallViewportRoute(viewportConfigured, viewportMode, resolvedViewportMode)
        val viewportCompatFallbackEnabled =
            viewportEnabledBase && requestedViewportMode == ViewportApplyMode.AUTO &&
                    resolvedViewportMode == ViewportApplyMode.SYSTEM
        val resolvedFontMode = resolveFontMode(policy, fontScaleActive, fontMode)
        val fontRouteEnabled = resolvedFontMode != FontMode.OFF
        val fieldRewriteEnabled = resolvedFontMode == FontMode.FIELD_REWRITE
        val emulationEnabled = resolvedFontMode == FontMode.EMULATION
        val automaticDomainPlan = FontHookArbitration.resolveDomainPlan(
            fontRouteEnabled,
            fieldRewriteEnabled,
            flutterSettingsFontEnabled,
            hyperOsNativeFlutterEnabled,
        )
        var automaticDomains = toDomainSet(automaticDomainPlan)
        if (emulationEnabled) automaticDomains = mergeDomains(
            automaticDomains,
            setOf(
                FontHookDomainRegistry.ID_SYSTEM_SERVER_FONT,
                FontHookDomainRegistry.ID_ACTIVITY_THREAD_FONT
            ),
        )
        var builtinDomains =
            FontHookDomainRegistry.orderedKnownSubset(packageBuiltinDomains.orEmpty())
        val override = hookDomainOverride ?: HookDomainOverride.automatic()
        val customPathEffective =
            override.customPathEnabled && resolvedFontMode == FontMode.FIELD_REWRITE
        if (!customPathEffective) automaticDomains = mergeDomains(automaticDomains, builtinDomains)
        else builtinDomains = emptySet()
        val shapedDomains = automaticDomains.toMutableSet()
        if (debug.forceFlutterSettings) {
            if (debug.flutterSettingsOnly) shapedDomains.clear()
            shapedDomains.add(FontHookDomainRegistry.ID_FLUTTER_SETTINGS)
        }
        if (debug.disableTextViewAbsoluteRewrite) shapedDomains.remove(FontHookDomainRegistry.ID_TEXTVIEW_ABSOLUTE_REWRITE)
        if (debug.disableActivityThreadFont) shapedDomains.remove(FontHookDomainRegistry.ID_ACTIVITY_THREAD_FONT)
        val hookDomainSource: String
        val finalDomains: Set<String>
        if (customPathEffective) {
            finalDomains =
                filterDomainsForResolvedMode(override.enabledKnownDomains, resolvedFontMode)
            hookDomainSource = "custom"
        } else {
            finalDomains = shapedDomains
            hookDomainSource = "auto"
        }
        val domainPlan = HookDomainPlan(
            finalDomains, builtinDomains, override.unknownDomains,
            hookDomainSource, automaticDomainPlan.reason ?: "none",
        )
        val fontDomainPlan = domainPlan.toFontDomainPlan()
        /**
         * Whether the resource-write hooks install.
         *
         * This used to require the font emulation mode, which coupled an independent
         * capability to a font decision: with the font route off, `ResourcesManager` never
         * installed, so every `Resources` it created kept the unprojected density while the
         * instances reached through `ResourcesImpl.updateConfiguration` carried the target.
         * QQ then read two different `Configuration.densityDpi` values for the same process
         * and killed itself in `GlobalDisplayMetricsManager.checkChangeOfSysDensity`.
         *
         * The viewport route needs the same hook for its own reason, so the flag now
         * answers "does any projection need to write resources", not "is font emulating".
         */
        val resourcesWrite =
            !debug.flutterSettingsOnly && (emulationEnabled || viewportEnabledBase)
        /**
         * The primary projection layer.
         *
         * `ResourcesImpl` owns the resolved configuration object and resolves once per
         * resource identity, so it is where a projection belongs in every mode. It also
         * re-seeds the `Resources` that `ResourcesManager` creates, which is what keeps one
         * process from holding two different densities.
         */
        val resourcesImpl = resourcesWrite || domainPlan.hasResourcesFont()
        /**
         * The read route carries viewport only for the compat mode.
         *
         * `ResourcesImpl` resolves and caches the projection per Resources identity, so it
         * is the primary layer for the system mode. Installing the read route there puts
         * DPIS code on `Resources.getDisplayMetrics()`, which QQ calls from inside its
         * asynchronous inflater: on device that pushed 147 of its 192 inflate passes back
         * onto the main thread (208 of 208 stayed asynchronous with DPIS off) and made one
         * `TextView` construction cost 7.9 ms instead of 1.4 ms.
         *
         * `compat` normally keeps the route because its projection is defined as an app-process
         * read-time rewrite. QQ is the measured exception: its asynchronous inflater pays this
         * hook on the main thread, while its ResourcesImpl projection already owns the target.
         * Re-enable the QQ route only if that ResourcesImpl ownership stops holding.
         */
        val resourcesReadViewport =
            !debug.flutterSettingsOnly && viewportEnabledBase &&
                    (resolvedViewportMode == ViewportApplyMode.COMPAT || viewportCompatFallbackEnabled) &&
                    !QqCompatReadRoutePolicy.suppressViewportRead(packageName, resolvedViewportMode)
        val readPolicy = ResourcesReadHookPolicy(
            resourcesReadViewport,
            !debug.flutterSettingsOnly && fieldRewriteEnabled && domainPlan.hasResourcesFont(),
            // The font-metrics route is independent of the viewport route: a
            // font-only process still needs scaledDensity. Viewport work inside
            // the read hooks stays gated by viewportHandlingEnabled, so enabling
            // this flag cannot re-open the viewport resolver.
            !debug.flutterSettingsOnly && emulationEnabled && domainPlan.hasResourcesFont(),
        )
        /**
         * Install the read hook only when one of its gates can pass.
         *
         * The hook is charged to every `Resources.getDisplayMetrics` and
         * `getConfiguration` call. All three of its gates are decided here, so a process
         * where none of them passes installs a hook whose every callback returns at the
         * first check; QQ is that process, and it calls `getDisplayMetrics` from inside
         * its asynchronous inflater. Staying on [resourcesImpl] instead would install it
         * for every viewport route, including the ones that resolve nothing there.
         */
        val resourcesRead = readPolicy.viewportHandlingEnabled ||
            readPolicy.configurationFontOverrideEnabled ||
            readPolicy.metricsTargetFontOverrideEnabled
        val resourcesHooks = resourcesWrite || resourcesImpl || resourcesRead
        val activityThread = domainPlan.hasActivityThreadFont() && !debug.flutterSettingsOnly
        val textView = domainPlan.hasTextViewHooks() && !debug.flutterSettingsOnly
        val webView = domainPlan.hasWebViewTextZoom() && !debug.flutterSettingsOnly
        val probes = policy?.probeHooksEnabled == true
        val probeMode = resolveProbeInstallMode(policy, probes)
        val reason = PlanReason(
            "font=${resolvedFontMode.name.lowercase()}, viewport=$resolvedViewportMode, domain=${domainPlan.reason}",
            resolveFallbackReason(
                viewportConfigured, viewportMode, resolvedViewportMode, fontScaleActive, fontMode,
                resolvedFontMode, systemHooksEnabled, policy
            ),
            if (debug.flutterSettingsOnly) "debug-flutter-settings-only" else "none",
            if (debug.flutterSettingsOnly) "flutter-settings-only" else resolveDebugReason(debug),
        )
        return HookExecutionPlan(
            resolvedFontMode,
            viewportEnabledBase,
            resourcesHooks,
            resourcesWrite,
            resourcesImpl,
            resourcesRead,
            readPolicy,
            activityThread,
            textView,
            webView,
            domainPlan.hasFlutterSettings(),
            domainPlan.hasHyperOsNativeFlutter() && !debug.flutterSettingsOnly,
            resourcesHooks && probes,
            viewportEnabledBase && probes,
            fontDomainPlan,
            domainPlan,
            reason,
            resolvedViewportMode,
            requestedViewportMode,
            viewportCompatFallbackEnabled,
            toFontApplyMode(resolvedFontMode),
            debug.forceFlutterSettings,
            debug.flutterSettingsOnly,
            debug.disableTextViewAbsoluteRewrite,
            debug.disableActivityThreadFont,
            probes,
            probeMode,
            domainPlan.enabledDomainsCsv(),
            domainPlan.source,
            domainPlan.builtinDomainsCsv(),
            domainPlan.unknownDomainsCsv(),
        )
    }

    @JvmStatic
    fun resolveViewportHookEnabled(
        policy: HookRuntimePolicy?,
        viewportConfigured: Boolean,
        viewportMode: String?
    ): Boolean {
        if (!viewportConfigured) return false
        val enabled = policy?.systemServerHooksEnabled ?: true
        val resolved = EffectiveModeResolver.resolveViewportMode(viewportMode, enabled)
        return shouldInstallViewportRoute(true, viewportMode, resolved)
    }

    private fun shouldInstallViewportRoute(
        configured: Boolean,
        requested: String?,
        resolved: String
    ): Boolean {
        if (!configured) return false
        ViewportApplyMode.normalize(requested)
        return resolved == ViewportApplyMode.COMPAT || resolved == ViewportApplyMode.SYSTEM
    }

    @JvmStatic
    fun resolveFontMode(
        policy: HookRuntimePolicy?,
        fontScaleActive: Boolean,
        fontMode: String?
    ): FontMode {
        if (!fontScaleActive) return FontMode.OFF
        val normalized = EffectiveModeResolver.resolveFontMode(
            fontMode,
            policy?.systemServerHooksEnabled ?: true
        )
        return when (normalized) {
            FontApplyMode.SYSTEM_EMULATION -> FontMode.EMULATION
            FontApplyMode.FIELD_REWRITE -> FontMode.FIELD_REWRITE
            else -> FontMode.OFF
        }
    }

    @JvmStatic
    fun resolveProbeInstallMode(policy: HookRuntimePolicy?): String =
        resolveProbeInstallMode(policy, policy?.probeHooksEnabled == true)

    private fun resolveProbeInstallMode(policy: HookRuntimePolicy?, requested: Boolean): String =
        when {
            requested -> "full"
            policy?.systemServerSafeModeEnabled == true -> "safe mode"
            else -> "probe disabled"
        }

    private fun toFontApplyMode(mode: FontMode) = when (mode) {
        FontMode.EMULATION -> FontApplyMode.SYSTEM_EMULATION
        FontMode.FIELD_REWRITE -> FontApplyMode.FIELD_REWRITE
        FontMode.OFF -> FontApplyMode.OFF
    }

    private fun resolveFallbackReason(
        viewportConfigured: Boolean, requestedViewport: String?, resolvedViewport: String,
        fontScaleActive: Boolean, requestedFont: String?, resolvedFont: FontMode,
        systemHooks: Boolean, policy: HookRuntimePolicy?,
    ): String = when {
        !systemHooks && ViewportApplyMode.SYSTEM_EMULATION == ViewportApplyMode.normalize(
            requestedViewport
        ) &&
                ViewportApplyMode.OFF == resolvedViewport -> "viewport-system-hooks-off"

        !systemHooks && fontScaleActive && FontApplyMode.SYSTEM_EMULATION == FontApplyMode.normalize(
            requestedFont
        ) &&
                resolvedFont == FontMode.OFF -> "font-system-hooks-off"

        policy?.systemServerSafeModeEnabled == true -> "safe-mode"
        !viewportConfigured && !fontScaleActive -> "inactive"
        else -> "none"
    }

    private fun resolveDebugReason(debug: DebugFontOverride): String = buildList {
        if (debug.forceFlutterSettings) add("force-flutter-settings")
        if (debug.disableTextViewAbsoluteRewrite) add("disable-textview-absolute")
        if (debug.disableActivityThreadFont) add("disable-activity-thread-font")
    }.joinToString("+").ifEmpty { "none" }

    private fun toDomainSet(plan: FontHookArbitration.FontDomainPlan?): Set<String> = buildSet {
        if (plan == null) return@buildSet
        if (plan.resourcesFontEnabled) add(FontHookDomainRegistry.ID_RESOURCES_FONT)
        if (plan.textViewSpRewriteEnabled) add(FontHookDomainRegistry.ID_TEXTVIEW_SP_REWRITE)
        if (plan.textViewAbsoluteRewriteEnabled) add(FontHookDomainRegistry.ID_TEXTVIEW_ABSOLUTE_REWRITE)
        if (plan.textViewCurrentPxFallbackEnabled) add(FontHookDomainRegistry.ID_TEXTVIEW_CURRENT_PX_FALLBACK)
        if (plan.paintFallbackEnabled) add(FontHookDomainRegistry.ID_PAINT_TEXT_SIZE_FALLBACK)
        if (plan.webViewTextZoomEnabled) add(FontHookDomainRegistry.ID_WEBVIEW_TEXT_ZOOM)
        if (plan.flutterSettingsEnabled) add(FontHookDomainRegistry.ID_FLUTTER_SETTINGS)
        if (plan.hyperOsNativeFlutterEnabled) add(FontHookDomainRegistry.ID_HYPEROS_NATIVE_FLUTTER)
    }.let(FontHookDomainRegistry::orderedKnownSubset)

    private fun mergeDomains(left: Set<String>, right: Set<String>) =
        FontHookDomainRegistry.orderedKnownSubset(left + right)

    private fun filterDomainsForResolvedMode(domains: Set<String>, mode: FontMode): Set<String> =
        FontHookDomainRegistry.orderedKnownSubset(domains).toMutableSet().apply {
            if (mode != FontMode.EMULATION) remove(FontHookDomainRegistry.ID_ACTIVITY_THREAD_FONT)
        }
}
