package io.github.kwensiu.dpis.settings

/** Settings presentation capabilities exposed to the main workspace shell. */
interface SettingsActions {
    fun state(): SettingsUiState
    fun setHooks(enabled: Boolean)
    fun setSafeMode(enabled: Boolean)
    fun setGlobalLog(enabled: Boolean)
    fun setHomeActivationDetection(enabled: Boolean)
    fun openLogs()
    fun openNotifications()
    fun setLauncherHidden(hidden: Boolean)
    fun openFontDebug()
    fun openFontLibrary()
    fun openExperimental()
    fun openTheme()
    fun setLanguage(tag: String)
    fun openLanguage()
    fun openBackup()
    fun openCacheManagement()
    fun confirmImport()
    fun dismissImport()
    fun restartOnboarding()
    fun openAbout()
    fun openDonate()
}
