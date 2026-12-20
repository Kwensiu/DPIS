package io.github.kwensiu.dpis.templates.ui

import android.content.Intent
import android.os.Bundle
import io.github.kwensiu.dpis.MainActivity

/**
 * The sole Activity-facing entry point for the template workspace.
 *
 * This keeps retained route state, platform-result forwarding, and Compose presentation setup
 * in the template module. MainActivity only supplies its generic shell query and lifecycle
 * callbacks.
 */
class TemplateWorkspaceActivitySession(
    activity: MainActivity,
    initialQuery: String,
    initialState: State? = null,
    refreshPresentation: Runnable,
) {
    /** Opaque retained state for this module; the app shell never handles route internals. */
    class State internal constructor(internal val route: TemplateWorkspaceCoordinator.RouteState)

    private val coordinator = TemplateWorkspaceCoordinator(
        activity,
        TemplateWorkspaceActivityHost(activity, refreshPresentation),
        initialQuery,
        initialState?.route ?: TemplateWorkspaceCoordinator.RouteState(),
    )

    fun restore(savedState: Bundle?) = coordinator.restoreRoute(savedState)

    fun present(query: String) = coordinator.present(query)

    fun restoreForConfiguration(query: String) = coordinator.restoreForConfiguration(query)

    fun handleActivityResult(requestCode: Int, data: Intent?) =
        coordinator.handleActivityResult(requestCode, data)

    fun saveState(outState: Bundle) = coordinator.saveRoute(outState)

    fun retainedState() = State(coordinator.route())

    fun presentationSource(onQueryChanged: (String) -> Unit) =
        coordinator.presentationSource(onQueryChanged)

    fun quickItemCount() = coordinator.quickTemplateCount()

    fun onDestroy() = coordinator.onDestroy()
}
