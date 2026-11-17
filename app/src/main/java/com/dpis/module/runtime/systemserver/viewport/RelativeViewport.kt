package com.dpis.module.runtime.systemserver.viewport

import android.content.res.Configuration
import android.graphics.Rect
import android.os.Process
import com.dpis.module.config.PerAppDisplayConfig
import com.dpis.module.diagnostics.RuntimeHotPathEvents
import com.dpis.module.runtime.probe.RuntimeClock
import com.dpis.module.runtime.systemserver.diagnostics.HookLog
import com.dpis.module.runtime.systemserver.selection.PackageUidResolver
import com.dpis.module.hooks.RuntimeOwner
import com.dpis.module.viewport.PerAppDisplayEnvironment
import com.dpis.module.viewport.PerAppDisplayOverrideCalculator
import com.dpis.module.viewport.ViewportConfigurationScope
import com.dpis.module.viewport.ViewportRuntimeMarkerBridge
import com.dpis.module.viewport.ViewportSourceSnapshot
import com.dpis.module.viewport.window.WindowScopeKind
import com.dpis.module.viewport.window.WindowScopeResolver
import com.dpis.module.viewport.diagnostics.ViewportAuditObservation
import com.dpis.module.viewport.diagnostics.ViewportRuntimeAudit
import kotlin.math.abs
import kotlin.math.round

/**
 * Relative scale on system_server. A current marker keeps the configuration.
 * A complete marker may be reused only for display-scoped results. An empty
 * display marker may be scaled once and then published. A window-scoped resize
 * may be applied to the window but must not publish or consume a display baseline.
 */
object RelativeViewport {
    @JvmStatic
    fun resolve(
        packageName: String?,
        configuration: Configuration?,
        widthPx: Int,
        heightPx: Int,
        config: PerAppDisplayConfig?,
        userId: Int? = null,
        actualWindowBounds: Rect? = null,
    ): PerAppDisplayEnvironment? {
        if (packageName == null || configuration == null || config == null ||
            !config.targetViewportSpec.isRelativeScale()
        ) {
            return null
        }
        var marker = ViewportRuntimeMarkerBridge.read(
            packageName,
            config.targetViewportSpec.fingerprint(),
            RuntimeClock.crossProcessMarkerMillis(),
            userId ?: currentUserId(),
        )
        if (isStaleMarker(marker)) {
            marker = ViewportRuntimeMarkerBridge.readAllowingStale(
                packageName,
                config.targetViewportSpec.fingerprint(),
                RuntimeClock.crossProcessMarkerMillis(),
                userId ?: currentUserId(),
            )
        }
        val scopeDecision = WindowScopeResolver.resolve(
            configuration,
            null,
            actualWindowBounds ?: Rect(0, 0, widthPx, heightPx),
        )
        val scope = when (scopeDecision.kind) {
            WindowScopeKind.WINDOW -> ViewportSourceSnapshot.SCOPE_WINDOW
            WindowScopeKind.DISPLAY -> ViewportSourceSnapshot.SCOPE_DISPLAY
            WindowScopeKind.UNKNOWN -> ViewportSourceSnapshot.SCOPE_UNKNOWN
        }
        if (isAlreadyApplied(configuration, scope, marker)) {
            return keepingCurrentDp(configuration, widthPx, heightPx)
        }
        val record = marker.record
        if (record != null && canReuseCompleteMarkerResult(configuration, marker, scope)) {
            return PerAppDisplayEnvironment(
                record.resultWidthDp,
                record.resultHeightDp,
                record.resultSmallestWidthDp,
                record.resultDensityDpi,
                widthPx,
                heightPx,
            )
        }
        if (!canDeriveFromSystemServerSource(configuration, marker, scope)) {
            return null
        }
        return PerAppDisplayOverrideCalculator.calculate(
            configuration, widthPx, heightPx, config.targetViewportSpec,
        )
    }

    @JvmStatic
    fun gate(
        entryName: String?,
        packageName: String?,
        source: Configuration?,
        environment: PerAppDisplayEnvironment?,
        config: PerAppDisplayConfig?,
        userId: Int? = null,
        actualWindowBounds: Rect? = null,
    ): PerAppDisplayEnvironment? {
        if (environment == null || config == null || !config.targetViewportSpec.isRelativeScale()) {
            return environment
        }
        val windowScope = actualWindowBounds?.let {
            WindowScopeResolver.resolve(source, null, it)
        }
        if (actualWindowBounds != null && windowScope?.kind != WindowScopeKind.DISPLAY) {
            val detail = "entry=${entryName ?: "unknown"}, publishAttempted=false, " +
                "publishResult=not_attempted, reason=window_scope"
            RuntimeHotPathEvents.event(
                packageName,
                "viewport",
                "viewport_marker_gate",
                "marker_publish_skipped",
                detail,
                "system_server",
            )
            HookLog.logRuntimeEvidence(entryName, "marker_publish_skipped", packageName, userId, detail)
            return environment
        }
        val displaySizedWindow = if (actualWindowBounds != null) {
            windowScope?.kind == WindowScopeKind.DISPLAY
        } else {
            coversEnvironmentPixels(source, environment)
        }
        if (publish(
                entryName,
                packageName,
                source,
                environment,
                config,
                displaySizedWindow,
                userId,
                actualWindowBounds,
            )
        ) {
            return environment
        }
        HookLog.logRelativeMarkerPublishFailed(
            entryName,
            packageName,
            "${config.targetViewportSpec}",
        )
        return null
    }

    @JvmStatic
    fun gateLaunchViewportMarker(
        packageName: String?,
        baseConfiguration: Configuration?,
        environment: PerAppDisplayEnvironment?,
        config: PerAppDisplayConfig?,
        userId: Int? = null,
        actualWindowBounds: Rect? = null,
    ): PerAppDisplayEnvironment? = resolveMarkerGatedEnvironment(
        "launch-activity-item",
        packageName,
        baseConfiguration,
        null,
        environment,
        config,
        userId,
        actualWindowBounds,
    )
    /**
     * DisplayInfo is accepted because callers already captured it with the
     * configuration. The marker itself is read from the configuration.
     */
    @JvmStatic
    @Suppress("UNUSED_PARAMETER")
    fun resolveMarkerGatedEnvironment(
        entryName: String?,
        packageName: String?,
        configuration: Configuration?,
        displayInfo: Any?,
        environment: PerAppDisplayEnvironment?,
        config: PerAppDisplayConfig?,
        userId: Int? = null,
        actualWindowBounds: Rect? = null,
    ): PerAppDisplayEnvironment? = gate(
        entryName,
        packageName,
        configuration,
        environment,
        config,
        userId,
        actualWindowBounds,
    )

    @JvmStatic
    fun isAlreadyApplied(
        configuration: Configuration?,
        scope: String?,
        marker: ViewportRuntimeMarkerBridge.ParseResult?,
    ): Boolean {
        val record = marker?.record
        if (configuration == null || marker == null || !marker.hit || record == null) {
            return false
        }
        val sourceSignature = ViewportRuntimeMarkerBridge.configurationSignature(
            configuration.screenWidthDp,
            configuration.screenHeightDp,
            configuration.smallestScreenWidthDp,
            configuration.densityDpi,
            scope,
        )
        return sourceSignature == record.resultSignature
    }

    @JvmStatic
    fun hasCompleteMarkerResult(marker: ViewportRuntimeMarkerBridge.ParseResult?): Boolean {
        val record = marker?.record
        return marker != null &&
                marker.hit &&
                record != null &&
                record.resultWidthDp > 0 &&
                record.resultHeightDp > 0 &&
                record.resultSmallestWidthDp > 0 &&
                record.resultDensityDpi > 0
    }

    @JvmStatic
    fun canReuseCompleteMarkerResult(
        configuration: Configuration?,
        marker: ViewportRuntimeMarkerBridge.ParseResult?,
        scope: String = ViewportSourceSnapshot.SCOPE_DISPLAY,
    ): Boolean {
        val record = marker?.record ?: return false
        return scope == ViewportSourceSnapshot.SCOPE_DISPLAY &&
                hasCompleteMarkerResult(marker) &&
                sameOrientation(configuration, record.resultWidthDp, record.resultHeightDp)
    }

    @JvmStatic
    fun environmentMatchesMarkerResult(
        environment: PerAppDisplayEnvironment?,
        marker: ViewportRuntimeMarkerBridge.ParseResult?,
    ): Boolean {
        val record = marker?.record ?: return false
        return environment != null &&
                hasCompleteMarkerResult(marker) &&
                environment.widthDp == record.resultWidthDp &&
                environment.heightDp == record.resultHeightDp &&
                environment.smallestWidthDp == record.resultSmallestWidthDp &&
                environment.densityDpi == record.resultDensityDpi
    }

    @JvmStatic
    fun canDeriveFromSystemServerSource(
        configuration: Configuration?,
        marker: ViewportRuntimeMarkerBridge.ParseResult?,
        scope: String = ViewportSourceSnapshot.SCOPE_DISPLAY,
    ): Boolean = configuration != null &&
            scope == ViewportSourceSnapshot.SCOPE_DISPLAY &&
            !ViewportConfigurationScope.isWindowScoped(configuration) &&
            marker != null &&
            marker.reason == "empty"

    @JvmStatic
    fun isStaleMarker(marker: ViewportRuntimeMarkerBridge.ParseResult?): Boolean =
        marker != null && !marker.hit && marker.reason == "stale"

    private fun keepingCurrentDp(
        configuration: Configuration,
        widthPx: Int,
        heightPx: Int,
    ): PerAppDisplayEnvironment = PerAppDisplayEnvironment(
        configuration.screenWidthDp,
        configuration.screenHeightDp,
        configuration.smallestScreenWidthDp,
        configuration.densityDpi,
        widthPx,
        heightPx,
    )

    private fun sameOrientation(
        configuration: Configuration?,
        widthDp: Int,
        heightDp: Int
    ): Boolean {
        if (configuration == null ||
            configuration.screenWidthDp <= 0 ||
            configuration.screenHeightDp <= 0 ||
            widthDp <= 0 ||
            heightDp <= 0
        ) {
            return true
        }
        val sourceCompare = configuration.screenWidthDp.compareTo(configuration.screenHeightDp)
        val resultCompare = widthDp.compareTo(heightDp)
        return sourceCompare == 0 || resultCompare == 0 || sourceCompare == resultCompare
    }

    /**
     * A full-display window reconstructs the same pixels as the display, so its
     * launch result can establish the display baseline. A smaller window cannot.
     */
    private fun coversEnvironmentPixels(
        source: Configuration?,
        environment: PerAppDisplayEnvironment?,
    ): Boolean {
        if (source == null || environment == null || source.densityDpi <= 0 ||
            source.screenWidthDp <= 0 || source.screenHeightDp <= 0 ||
            environment.widthPx <= 0 || environment.heightPx <= 0
        ) {
            return false
        }
        val density = source.densityDpi / 160f
        val width = round(source.screenWidthDp * density).toInt()
        val height = round(source.screenHeightDp * density).toInt()
        return abs(width - environment.widthPx) <= 1 && abs(height - environment.heightPx) <= 1
    }

    private fun publish(
        entryName: String?,
        packageName: String?,
        source: Configuration?,
        environment: PerAppDisplayEnvironment?,
        config: PerAppDisplayConfig?,
        displaySizedWindow: Boolean = false,
        userId: Int? = null,
        actualWindowBounds: Rect? = null,
    ): Boolean {
        if (source == null || environment == null || config == null ||
            !config.targetViewportSpec.isEnabled()
        ) {
            val detail = "publishAttempted=false, publishResult=invalid_input, " +
                "targetEnabled=${config?.targetViewportSpec?.isEnabled == true}"
            RuntimeHotPathEvents.event(
                packageName,
                "viewport",
                "viewport_marker_gate",
                "marker_publish_rejected",
                detail,
                "system_server",
            )
            HookLog.logRuntimeEvidence(entryName, "marker_publish_rejected", packageName, userId, detail)
            return false
        }
        val windowScoped = ViewportConfigurationScope.isWindowScoped(
            source,
            null,
            actualWindowBounds,
        )
        val scope = if (windowScoped && !displaySizedWindow) {
            ViewportSourceSnapshot.SCOPE_WINDOW
        } else {
            ViewportSourceSnapshot.SCOPE_DISPLAY
        }
        val sourceSignature = ViewportRuntimeMarkerBridge.configurationSignature(
            source.screenWidthDp,
            source.screenHeightDp,
            source.smallestScreenWidthDp,
            source.densityDpi,
            scope,
        )
        val targetSignature = ViewportRuntimeMarkerBridge.configurationSignature(
            environment.widthDp,
            environment.heightDp,
            environment.smallestWidthDp,
            environment.densityDpi,
            scope,
        )
        if (config.targetViewportSpec.isRelativeScale() && windowScoped && !displaySizedWindow) {
            // A window result is local to this launch. The shared marker is the
            // display baseline consumed by later ActivityRecord restarts.
            val marker = ViewportRuntimeMarkerBridge.read(
                packageName,
                config.targetViewportSpec.fingerprint(),
                RuntimeClock.crossProcessMarkerMillis(),
                userId ?: currentUserId(),
            )
            val reused = marker.hit &&
                marker.record?.scope == ViewportSourceSnapshot.SCOPE_DISPLAY
            ViewportRuntimeAudit.observeIfActive {
                ViewportAuditObservation(
                    packageName = packageName.orEmpty(),
                    generation = 0L,
                    owner = RuntimeOwner.SYSTEM_SERVER,
                    actor = RuntimeOwner.SYSTEM_SERVER,
                    scope = scope,
                    sourceSignature = sourceSignature,
                    inputSignature = sourceSignature,
                    expectedSignature = targetSignature,
                    actualSignature = targetSignature,
                    writes = false,
                    publishesDisplayBaseline = false,
                )
            }
            val detail = "publishAttempted=false, publishResult=${if (reused) "reused" else "not_reused"}, " +
                "reason=window_scoped, scope=$scope, targetFp=${config.targetViewportSpec.fingerprint()}"
            RuntimeHotPathEvents.event(
                packageName,
                "viewport",
                "viewport_marker_gate",
                "marker_publish_skipped",
                detail,
                "system_server",
            )
            HookLog.logRuntimeEvidence(entryName, "marker_publish_skipped", packageName, userId, detail)
            return reused
        }
        val effectStart = ViewportRuntimeAudit.startTiming()
        val published = ViewportRuntimeMarkerBridge.publishSystemServerRecord(
            packageName,
            config.targetViewportSpec,
            ConfigurationMarker(source),
            EnvironmentMarker(environment),
            scope,
            RuntimeClock.crossProcessMarkerMillis(),
            userId ?: currentUserId(),
        )
        val publishDetail = "publishAttempted=true, publishResult=${if (published) "published" else "failed"}, " +
            "scope=$scope, targetFp=${config.targetViewportSpec.fingerprint()}, " +
            "sourceSig=$sourceSignature, resultSig=$targetSignature"
        RuntimeHotPathEvents.event(
            packageName,
            "viewport",
            "viewport_marker_gate",
            "marker_publish_result",
            publishDetail,
            "system_server",
        )
        HookLog.logRuntimeEvidence(entryName, "marker_publish_result", packageName, userId, publishDetail)
        val effectTiming = ViewportRuntimeAudit.finishTiming(effectStart)
        ViewportRuntimeAudit.observeIfActive {
            ViewportAuditObservation(
                packageName = packageName.orEmpty(),
                generation = 0L,
                owner = RuntimeOwner.SYSTEM_SERVER,
                actor = RuntimeOwner.SYSTEM_SERVER,
                scope = scope,
                sourceSignature = sourceSignature,
                inputSignature = sourceSignature,
                expectedSignature = targetSignature,
                actualSignature = targetSignature,
                writes = published,
                 timing = effectTiming,
                publishesDisplayBaseline = scope == ViewportSourceSnapshot.SCOPE_DISPLAY,
            )
        }
        return published
    }

    private fun currentUserId(): Int = try {
        PackageUidResolver.userIdFromUid(Process.myUid()) ?: 0
    } catch (_: RuntimeException) {
        0
    }


    private class ConfigurationMarker(
        private val configuration: Configuration,
    ) : ViewportRuntimeMarkerBridge.ConfigurationLike {
        override fun widthDp(): Int = configuration.screenWidthDp

        override fun heightDp(): Int = configuration.screenHeightDp

        override fun smallestWidthDp(): Int = configuration.smallestScreenWidthDp

        override fun densityDpi(): Int = configuration.densityDpi
    }

    private class EnvironmentMarker(
        private val environment: PerAppDisplayEnvironment,
    ) : ViewportRuntimeMarkerBridge.ConfigurationLike {
        override fun widthDp(): Int = environment.widthDp

        override fun heightDp(): Int = environment.heightDp

        override fun smallestWidthDp(): Int = environment.smallestWidthDp

        override fun densityDpi(): Int = environment.densityDpi
    }
}
