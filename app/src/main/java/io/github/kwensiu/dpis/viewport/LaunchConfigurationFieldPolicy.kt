package io.github.kwensiu.dpis.viewport

/**
 * Decides whether system_server may rewrite a launch `Configuration`.
 *
 * A window-scoped launch is a temporary smaller surface. Its Configuration is
 * owned by the platform for that launch, so a window-local viewport or
 * launch-only `fontScale` is not written there. The app-process Resources
 * route owns the window projection instead.
 */
object LaunchConfigurationFieldPolicy {
    @JvmStatic
    fun replacesLaunchConfiguration(windowScoped: Boolean): Boolean = !windowScoped
}
