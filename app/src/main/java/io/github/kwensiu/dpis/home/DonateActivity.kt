package io.github.kwensiu.dpis.home

import android.content.Context
import android.content.Intent
import android.os.Bundle
import io.github.kwensiu.dpis.home.ui.installDonate
import io.github.kwensiu.dpis.settings.LocalizedActivity

class DonateActivity : LocalizedActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        installDonate()
    }

    companion object {
        @JvmStatic
        fun createIntent(context: Context): Intent =
            Intent(context, DonateActivity::class.java)
    }
}
