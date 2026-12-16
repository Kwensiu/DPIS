package io.github.kwensiu.dpis.settings

import android.os.Bundle
import io.github.kwensiu.dpis.settings.LocalizedActivity
import io.github.kwensiu.dpis.settings.ui.installThemeSettings

class ThemeSettingsActivity : LocalizedActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        installThemeSettings()
    }
}
