package io.github.kwensiu.dpis.settings.ui

import android.app.Activity
import android.content.Intent
import io.github.kwensiu.dpis.MainActivity

import io.github.kwensiu.dpis.settings.SettingsActions
import io.github.kwensiu.dpis.settings.SettingsUiState
import io.github.kwensiu.dpis.ui.SecondaryDestination
import io.github.kwensiu.dpis.ui.SecondaryNavigation

/**
 * Java-facing adapter that owns the settings controller's Activity session while MainActivity
 * remains the platform shell.
 */
class SettingsWorkspaceSession(
    private val activity: MainActivity,
    private val onComposeStateChanged: Runnable,
    private val secondaryNavigation: SecondaryNavigation,
) : SettingsActions {
    companion object {
        /** Stable Java entry point that avoids exposing Kotlin function types or internal classes. */
        @JvmStatic
        fun create(
            activity: Activity,
            onComposeStateChanged: Runnable,
            secondaryNavigation: SecondaryNavigation,
        ): SettingsWorkspaceSession {
            return SettingsWorkspaceSession(
                activity as MainActivity,
                onComposeStateChanged,
                secondaryNavigation,
            )
        }
    }

    private var controller: SystemServerSettingsPageController? = null
    private var composePresentationStarted = false

    fun ensureComposeController(): SystemServerSettingsPageController {
        val current = controller ?: SystemServerSettingsPageController(
            activity,
        ).also {
            controller = it
        }
        if (!composePresentationStarted) {
            current.startComposePresentation { onComposeStateChanged.run() }
            composePresentationStarted = true
        }
        return current
    }

    override fun state(): SettingsUiState = ensureComposeController().presentationState()

    override fun setHooks(enabled: Boolean) {
        ensureComposeController().setHooksEnabledFromPresentation(enabled)
    }

    override fun setSafeMode(enabled: Boolean) {
        ensureComposeController().setSafeModeFromPresentation(enabled)
    }

    override fun setGlobalLog(enabled: Boolean) {
        ensureComposeController().setGlobalLogFromPresentation(enabled)
    }

    override fun setHomeActivationDetection(enabled: Boolean) {
        ensureComposeController().setHomeActivationDetectionFromPresentation(enabled)
    }

    override fun openLogs() {
        secondaryNavigation.open(SecondaryDestination.Logs)
    }

    override fun openNotifications() {
        secondaryNavigation.open(SecondaryDestination.Notifications)
    }

    override fun setLauncherHidden(hidden: Boolean) {
        ensureComposeController().setLauncherHiddenFromPresentation(hidden)
    }

    override fun openFontDebug() {
        ensureComposeController().showFontDebugFromPresentation()
    }

    override fun openFontLibrary() {
        secondaryNavigation.open(SecondaryDestination.FontLibrary)
    }

    override fun openExperimental() {
        secondaryNavigation.open(SecondaryDestination.Experimental)
    }

    override fun openTheme() {
        secondaryNavigation.open(SecondaryDestination.Theme)
    }

    override fun setLanguage(tag: String): Boolean =
        ensureComposeController().setLanguageFromPresentation(tag)

    override fun openLanguage() {
        ensureComposeController().showLanguageFromPresentation()
    }

    override fun openBackup() {
        ensureComposeController().showConfigBackupFromPresentation()
    }

    override fun confirmImport() {
        ensureComposeController().confirmImportFromPresentation()
    }

    override fun dismissImport() {
        ensureComposeController().dismissImportFromPresentation()
    }

    override fun openCacheManagement() {
        secondaryNavigation.open(SecondaryDestination.CacheManagement)
    }

    override fun restartOnboarding() {
        activity.updateSession.restartOnboarding()
    }

    override fun openAbout() {
        secondaryNavigation.open(SecondaryDestination.About)
    }

    override fun openDonate() {
        secondaryNavigation.open(SecondaryDestination.Donate)
    }

    fun onStart() {
        controller?.onStart()
    }

    fun onResume() {
        controller?.onResume()
    }

    fun onStop() {
        controller?.onStop()
    }

    fun onServiceStateChanged() {
        controller?.onServiceStateChanged()
    }

    fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        controller?.onActivityResult(requestCode, resultCode, data)
    }

    fun onDestroy() {
        controller?.stopComposePresentation()
        controller = null
        composePresentationStarted = false
    }
}
