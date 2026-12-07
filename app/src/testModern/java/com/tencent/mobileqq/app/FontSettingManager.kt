package com.tencent.mobileqq.app

import android.content.Context
import android.content.res.Resources
import android.util.DisplayMetrics

class FontSettingManager {
    companion object {
        @JvmField
        var customMetrics: DisplayMetrics? = null
    }

    fun setCustomDensity(context: Context, density: Float, enabled: Boolean) = Unit

    fun needToSet(resources: Resources) = Unit

    fun doFontLevelSetting(context: Context, enabled: Boolean, fromUser: Boolean) = Unit
}
