package com.dpis.module.runtime.resources

import com.dpis.module.hooks.ProcessRuntimeSnapshotRegistry
import com.dpis.module.diagnostics.resources.ResourceProjectionDiagnostics
import com.dpis.module.viewport.ViewportConfigurationScope
import com.dpis.module.viewport.model.ResourceProjectionScope
import com.dpis.module.viewport.state.ResourceProjectionRegistry
import com.dpis.module.viewport.state.ScopeEpisodeState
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
        val scopeGeneration = ProcessRuntimeSnapshotRegistry.forPackage(packageName)?.generation
            ?: return null
        ResourceProjectionDiagnostics.observeScope(
            packageName,
            scopeGeneration,
            windowScoped,
        )
        val requestedScope = if (windowScoped) {
            ResourceProjectionScope.WINDOW
        } else {
            ResourceProjectionScope.DISPLAY
        }
        val expectedEpisodeState =
            if (windowScoped) ScopeEpisodeState.WINDOW else ScopeEpisodeState.DISPLAY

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
            if (scopeTransition.current != expectedEpisodeState) {
                return null
            }
        }
        return requestedScope
    }
}
