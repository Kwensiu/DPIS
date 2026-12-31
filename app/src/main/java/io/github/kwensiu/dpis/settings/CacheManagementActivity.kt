package io.github.kwensiu.dpis.settings

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import io.github.kwensiu.dpis.runtime.ConfigStoreFactory
import io.github.kwensiu.dpis.settings.ui.CacheManagementContent
import io.github.kwensiu.dpis.settings.ui.CacheManagementSession
import io.github.kwensiu.dpis.ui.WatchUiMode
import io.github.kwensiu.dpis.ui.design.ComposeDesignSystem

class CacheManagementActivity : LocalizedActivity() {
    private lateinit var session: CacheManagementSession

    private val saveLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            session.onSaveResult(result.resultCode == RESULT_OK, result.data?.data)
        }

    private val shareLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            session.onShareResult()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        session = CacheManagementSession(
            activity = this,
            createConfigStore = { ConfigStoreFactory.createLocalModuleConfigStore(applicationContext) },
            launchSavePicker = { saveLauncher.launch(it) },
            launchShareChooser = { shareLauncher.launch(it) },
            pendingSaveFileName = savedInstanceState?.getString(KEY_PENDING_SAVE_FILE_NAME),
            shareChooserPending = savedInstanceState?.getBoolean(KEY_SHARE_CHOOSER_PENDING) == true,
        )
        setContent {
            val mode = ThemeModeStore.getMode(this)
            ComposeDesignSystem(
                darkTheme = ThemeModeStore.resolveDarkTheme(mode, isSystemInDarkTheme()),
                dynamicColor = ThemeModeStore.isDynamicColorEnabled(this),
                themeColor = ThemeModeStore.getThemeColor(this),
                paletteStyle = ThemeModeStore.getPaletteStyle(this),
                colorSpecification = ThemeModeStore.getColorSpecification(this),
            ) {
                CacheManagementContent(
                    state = session.state,
                    onRetentionDaysChanged = session::saveRetentionDays,
                    onClear = session::clearCache,
                    onSave = session::launchSave,
                    onShare = session::sharePackage,
                    onDelete = session::deletePackage,
                    onBack = ::finish,
                    compactUi = WatchUiMode.shouldUseCompactUi(this),
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        session.refresh()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        val state = session.state
        outState.putString(KEY_PENDING_SAVE_FILE_NAME, state.pendingSaveFileName)
        outState.putBoolean(KEY_SHARE_CHOOSER_PENDING, state.shareChooserPending)
    }

    private companion object {
        const val KEY_PENDING_SAVE_FILE_NAME = "pending_save_file_name"
        const val KEY_SHARE_CHOOSER_PENDING = "share_chooser_pending"
    }
}
