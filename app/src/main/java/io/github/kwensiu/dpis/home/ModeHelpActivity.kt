package io.github.kwensiu.dpis.home

import android.os.Bundle
import io.github.kwensiu.dpis.home.ui.installModeHelp
import io.github.kwensiu.dpis.settings.LocalizedActivity

class ModeHelpActivity : LocalizedActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        installModeHelp()
    }
}
