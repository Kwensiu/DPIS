package io.github.kwensiu.dpis.viewport

import android.util.DisplayMetrics
import java.lang.reflect.Field
import java.lang.reflect.Method

// Bitmap's hidden setter aligns process-wide bitmap density with the resolved viewport.
@Suppress("PrivateApi", "DiscouragedPrivateApi")
private val SET_DEFAULT_DENSITY: Method? by lazy {
    runCatching {
        Class.forName("android.graphics.Bitmap")
            .getDeclaredMethod(
                "setDefaultDensity",
                Int::class.javaPrimitiveType,
            )
            .apply { isAccessible = true }
    }.getOrNull()
}

private val DENSITY_DEVICE_FIELD: Field? by lazy {
    runCatching {
        DisplayMetrics::class.java.getField("DENSITY_DEVICE")
    }.getOrNull()
}

object DensityOverride {
    @JvmStatic
    fun isValidTargetDpi(targetDpi: Int): Boolean = targetDpi > 0

    /**
     * Follow a resolved viewport density. The SDK stub hides DENSITY_DEVICE.
     * This did not stop the cover-edge stretch. See PerAppDisplayConfigSource.
     */
    @JvmStatic
    fun alignProcessBitmapDensity(densityDpi: Int) {
        if (!isValidTargetDpi(densityDpi)) {
            return
        }
        val current = readDeviceDensity()
        if (current == densityDpi || (current < 0 && lastProcessBitmapDensityDpi == densityDpi)) {
            return
        }
        if (current >= 0 && !writeDeviceDensity(densityDpi)) {
            return
        }
        lastProcessBitmapDensityDpi = densityDpi
        try {
            SET_DEFAULT_DENSITY?.invoke(null, densityDpi)
        } catch (_: Throwable) {
            // JVM stubs omit the hidden setter. The device density write above is the contract.
        }
    }

    @JvmStatic
    fun processBitmapDensityDpi(): Int {
        val current = readDeviceDensity()
        return if (current >= 0) current else lastProcessBitmapDensityDpi
    }

    @JvmStatic
    fun resetProcessBitmapDensityForTest() {
        lastProcessBitmapDensityDpi = 0
        val current = readDeviceDensity()
        if (current >= 0) {
            writeDeviceDensity(0)
        }
    }

    private var lastProcessBitmapDensityDpi = 0

    private fun readDeviceDensity(): Int =
        try {
            DENSITY_DEVICE_FIELD?.getInt(null) ?: -1
        } catch (_: Throwable) {
            -1
        }

    private fun writeDeviceDensity(densityDpi: Int): Boolean =
        try {
            DENSITY_DEVICE_FIELD?.let {
                it.setInt(null, densityDpi)
                true
            } ?: false
        } catch (_: Throwable) {
            false
        }

    @JvmStatic
    fun resolveDensityDpi(targetDpi: Int, currentDpi: Int): Int =
        if (isValidTargetDpi(targetDpi)) targetDpi else currentDpi

    @JvmStatic
    fun densityFromDpi(densityDpi: Int): Float = densityDpi / 160.0f

    @JvmStatic
    fun scaledDensityFrom(densityDpi: Int, fontScale: Float): Float =
        densityFromDpi(densityDpi) * (fontScale.takeIf { it > 0f } ?: 1f)
}
