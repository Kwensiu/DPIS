package io.github.kwensiu.dpis.home

import android.os.Bundle
import io.github.kwensiu.dpis.home.ui.installModeGuide
import io.github.kwensiu.dpis.settings.LocalizedActivity

class ModeGuideActivity : LocalizedActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        installModeGuide()
    }
}
