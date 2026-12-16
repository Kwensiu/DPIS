package io.github.kwensiu.dpis.settings.ui

import android.content.Context
import io.github.kwensiu.dpis.settings.InterfaceScaleStore
import io.github.kwensiu.dpis.settings.LegacyUiPreferenceKeys

fun interfaceScaleStore(context: Context): InterfaceScaleStore = InterfaceScaleStore(
    context.getSharedPreferences(InterfaceScaleStore.PREFS_NAME, Context.MODE_PRIVATE),
    context.getSharedPreferences(LegacyUiPreferenceKeys.GROUP, Context.MODE_PRIVATE),
)
