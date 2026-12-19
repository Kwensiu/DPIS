package io.github.kwensiu.dpis.settings

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.compose.foundation.isSystemInDarkTheme
import io.github.kwensiu.dpis.runtime.ConfigStoreFactory
import io.github.kwensiu.dpis.settings.ui.NotificationSettingsActivityContent
import io.github.kwensiu.dpis.settings.ThemeModeStore
import io.github.kwensiu.dpis.ui.design.ComposeDesignSystem
import io.github.kwensiu.dpis.ui.WatchUiMode

class NotificationSettingsActivity : LocalizedActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val config = ConfigStoreFactory.createLocalModuleConfigStore(applicationContext)
        setContent {
            val mode = ThemeModeStore.getMode(this)
            ComposeDesignSystem(
                darkTheme = ThemeModeStore.resolveDarkTheme(mode, isSystemInDarkTheme()),
                dynamicColor = ThemeModeStore.isDynamicColorEnabled(this),
                themeColor = ThemeModeStore.getThemeColor(this),
                paletteStyle = ThemeModeStore.getPaletteStyle(this),
                colorSpecification = ThemeModeStore.getColorSpecification(this),
            ) {
                NotificationSettingsActivityContent(
                    notificationsEnabled = config.notificationsEnabled,
                    scopeStopEnabled = config.scopeStopNotificationsEnabled,
                    hookReloadEnabled = config.hookReloadNotificationsEnabled,
                    diagnosticForegroundNotificationEnabled = config.diagnosticForegroundNotificationEnabled,
                    onNotificationsChanged = config::setNotificationsEnabled,
                    onScopeStopChanged = config::setScopeStopNotificationsEnabled,
                    onHookReloadChanged = config::setHookReloadNotificationsEnabled,
                    onDiagnosticForegroundNotificationChanged = config::setDiagnosticForegroundNotificationEnabled,
                    onBack = ::finish,
                    compactUi = WatchUiMode.shouldUseCompactUi(this),
                )
            }
        }
    }
}
