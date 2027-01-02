package io.github.kwensiu.dpis.ui

import android.app.Activity
import android.content.Intent
import io.github.kwensiu.dpis.about.AboutActivity
import io.github.kwensiu.dpis.about.OpenSourceLicenseActivity
import io.github.kwensiu.dpis.diagnostics.LogActivity
import io.github.kwensiu.dpis.fonts.ui.FontDetailActivity
import io.github.kwensiu.dpis.fonts.ui.FontLibraryActivity
import io.github.kwensiu.dpis.home.DonateActivity
import io.github.kwensiu.dpis.home.ModeGuideActivity
import io.github.kwensiu.dpis.home.ModeHelpActivity
import io.github.kwensiu.dpis.settings.CacheManagementActivity
import io.github.kwensiu.dpis.settings.ExperimentalSettingsActivity
import io.github.kwensiu.dpis.settings.NotificationSettingsActivity
import io.github.kwensiu.dpis.settings.ThemeSettingsActivity

/** App-shell adapter that resolves secondary destinations to concrete Activities. */
class SecondaryActivityNavigator(
    private val activity: Activity,
) : SecondaryNavigation {
    override fun open(destination: SecondaryDestination) {
        activity.startActivity(intentFor(destination))
    }

    private fun intentFor(destination: SecondaryDestination): Intent = when (destination) {
        SecondaryDestination.Theme -> Intent(activity, ThemeSettingsActivity::class.java)
        SecondaryDestination.About -> Intent(activity, AboutActivity::class.java)
        SecondaryDestination.Licenses -> Intent(activity, OpenSourceLicenseActivity::class.java)
        SecondaryDestination.Donate -> DonateActivity.createIntent(activity)
        SecondaryDestination.FontLibrary -> Intent(activity, FontLibraryActivity::class.java)
        is SecondaryDestination.FontDetail -> Intent(activity, FontDetailActivity::class.java)
            .putExtra(FontDetailActivity.EXTRA_FONT_ID, destination.fontId)
        SecondaryDestination.Experimental ->
            Intent(activity, ExperimentalSettingsActivity::class.java)
        SecondaryDestination.Logs -> Intent(activity, LogActivity::class.java)
        SecondaryDestination.ModeHelp -> Intent(activity, ModeHelpActivity::class.java)
        SecondaryDestination.ModeGuide -> Intent(activity, ModeGuideActivity::class.java)
        SecondaryDestination.Notifications -> Intent(activity, NotificationSettingsActivity::class.java)
        SecondaryDestination.CacheManagement -> Intent(activity, CacheManagementActivity::class.java)
    }
}
