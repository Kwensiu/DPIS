package com.dpis.module.resources.projection

import com.dpis.module.hooks.ProcessRuntimeSnapshotRegistry
import com.dpis.module.resources.diagnostics.ResourceProjectionDiagnostics
import com.dpis.module.resources.model.ResourceProjectionScope
import com.dpis.module.resources.state.ResourceProjectionRegistry
import com.dpis.module.resources.state.ScopeEpisodeState
import com.dpis.module.viewport.ViewportConfigurationScope
import com.dpis.module.viewport.window.WindowBoundsState

internal object ResourceProjectionEpisode {
    fun accept(
        callback: ResourceProjectionCallback,
        environment: ResourceProjectionEnvironment,
        windowScoped: Boolean,
        ownPixelsMatchDisplay: Boolean,
    ): ResourceProjectionScope? {
        val config = callback.config
        val resourceScope = callback.resourceScope
        val packageName = environment.packageName
        val windowScopedOverride = environment.windowScopedOverride
        ResourceProjectionDiagnostics.observeScope(
            packageName,
            ProcessRuntimeSnapshotRegistry.forPackage(packageName)?.generation ?: 0L,
            windowScoped,
        )
        val requestedScope = if (windowScoped) {
            ResourceProjectionScope.WINDOW
        } else {
            ResourceProjectionScope.DISPLAY
        }
        val scopeGeneration =
            ProcessRuntimeSnapshotRegistry.forPackage(packageName)?.generation ?: 0L
        val scopeTransition = ResourceProjectionRegistry.observeScope(
            resourceScope,
            packageName,
            scopeGeneration,
            requestedScope,
            confirmed = windowScopedOverride != null ||
                    ViewportConfigurationScope.isWindowScoped(config) ||
                    WindowBoundsState.matchesWindowConfiguration(packageName, config) ||
                    ownPixelsMatchDisplay,
        )
        ResourceProjectionRegistry.invalidateDecisionForScopeTransition(
            resourceScope,
            packageName,
            scopeGeneration,
            requestedScope,
            scopeTransition,
        )
        if (!scopeTransition.accepted) {
            ResourceProjectionDiagnostics.scopeTransitionRejected(
                packageName, scopeTransition.reason, scopeTransition.episode,
            )
            if (scopeTransition.current != when (requestedScope) {
                    ResourceProjectionScope.WINDOW -> ScopeEpisodeState.WINDOW
                    ResourceProjectionScope.DISPLAY -> ScopeEpisodeState.DISPLAY
                    ResourceProjectionScope.UNKNOWN -> ScopeEpisodeState.UNKNOWN
                }
            ) {
                return null
            }
        }
        return requestedScope
    }
}
