package com.tencent.mobileqq.app.utils

import android.content.Context
import android.content.res.Resources

class GlobalDisplayMetricsManager {
    fun adjustDisplayMetrics(context: Context) = Unit

    fun adjustDisplayMetrics(
        context: Context,
        density: Float,
        enabled: Boolean,
        fromUser: Boolean,
    ) = Unit

    fun densityResourceSetToOrigin(context: Context) = Unit

    fun checkDensity(resources: Resources) = Unit
}
