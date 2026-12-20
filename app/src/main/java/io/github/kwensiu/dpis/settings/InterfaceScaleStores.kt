package io.github.kwensiu.dpis.settings

import android.content.Context

fun interfaceScaleStore(context: Context): InterfaceScaleStore = InterfaceScaleStore(
    context.getSharedPreferences(InterfaceScaleStore.PREFS_NAME, Context.MODE_PRIVATE),
    context.getSharedPreferences(LegacyUiPreferenceKeys.GROUP, Context.MODE_PRIVATE),
)
