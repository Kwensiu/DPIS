package io.github.kwensiu.dpis.runtime.resources

import io.github.kwensiu.dpis.hooks.ProcessRuntimeSnapshotRegistry
import io.github.kwensiu.dpis.diagnostics.resources.ResourceProjectionDiagnostics
import io.github.kwensiu.dpis.viewport.ViewportConfigurationScope
import io.github.kwensiu.dpis.viewport.model.ResourceProjectionScope
import io.github.kwensiu.dpis.viewport.state.ResourceProjectionRegistry
import io.github.kwensiu.dpis.viewport.state.ScopeEpisodeState
import io.github.kwensiu.dpis.viewport.window.WindowBoundsState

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
