package io.github.kwensiu.dpis.settings

import android.os.Bundle
import io.github.kwensiu.dpis.settings.ui.installExperimentalSettings

class ExperimentalSettingsActivity : LocalizedActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        installExperimentalSettings()
    }
}
