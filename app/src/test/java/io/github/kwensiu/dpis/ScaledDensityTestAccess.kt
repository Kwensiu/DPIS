package io.github.kwensiu.dpis

import android.util.DisplayMetrics

/** Test-only access to the deprecated Android field, preserving its exact stored value. */
internal fun DisplayMetrics.readScaledDensity(): Float =
    DisplayMetrics::class.java.getField("scaledDensity").getFloat(this)

internal fun DisplayMetrics.writeScaledDensity(value: Float) {
    DisplayMetrics::class.java.getField("scaledDensity").setFloat(this, value)
}
