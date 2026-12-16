package io.github.kwensiu.dpis.updates.ui

import android.content.Context
import io.github.kwensiu.dpis.settings.LegacyUiPreferenceKeys
import io.github.kwensiu.dpis.updates.StartupDisclaimerStore

fun startupDisclaimerStore(context: Context): StartupDisclaimerStore = StartupDisclaimerStore(
    context.getSharedPreferences(StartupDisclaimerStore.PREFS_NAME, Context.MODE_PRIVATE),
    context.getSharedPreferences(LegacyUiPreferenceKeys.GROUP, Context.MODE_PRIVATE),
)
