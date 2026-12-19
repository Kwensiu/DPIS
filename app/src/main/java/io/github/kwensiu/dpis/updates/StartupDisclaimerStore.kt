package io.github.kwensiu.dpis.updates
import android.annotation.SuppressLint
import android.content.SharedPreferences
import io.github.kwensiu.dpis.settings.LegacyUiPreferenceKeys

class StartupDisclaimerStore(
    private val preferences: SharedPreferences,
    private val legacyPreferences: SharedPreferences?,
) {
    val isAccepted: Boolean
        get() {
            if (preferences.contains(KEY_ACCEPTED)) {
                return preferences.getBoolean(KEY_ACCEPTED, false)
            }
            return legacyPreferences != null &&
                legacyPreferences.getBoolean(
                    LegacyUiPreferenceKeys.KEY_STARTUP_DISCLAIMER_ACCEPTED,
                    false,
                )
        }

    @SuppressLint("UseKtx")
    fun setAccepted(accepted: Boolean): Boolean = preferences.edit()
        .putBoolean(KEY_ACCEPTED, accepted)
        .commit()

    internal companion object {
        const val PREFS_NAME = "dpis.startup_disclaimer"
        private const val KEY_ACCEPTED = "accepted"
    }
}
