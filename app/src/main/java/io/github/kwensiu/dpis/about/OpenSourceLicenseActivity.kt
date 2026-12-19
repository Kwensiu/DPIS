package io.github.kwensiu.dpis.about

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.core.net.toUri
import io.github.kwensiu.dpis.R
import io.github.kwensiu.dpis.about.ui.installOpenSourceLicenses
import io.github.kwensiu.dpis.settings.LocalizedActivity

class OpenSourceLicenseActivity : LocalizedActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        installOpenSourceLicenses(::openUrl)
    }

    private fun openUrl(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (_: ActivityNotFoundException) {
            if (isFinishing || isDestroyed) {
                return
            }
            Toast.makeText(this, R.string.about_link_open_failed, Toast.LENGTH_SHORT).show()
        }
    }
}
