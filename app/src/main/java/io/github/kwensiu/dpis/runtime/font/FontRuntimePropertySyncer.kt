package io.github.kwensiu.dpis.runtime.font

import io.github.kwensiu.dpis.fonts.runtime.FontApplyMode

object FontRuntimePropertySyncer {
    @JvmStatic
    fun buildTargetCommandForTest(
        packageName: String,
        fontScalePercent: Int,
        mode: String?,
        hyperOsNativeFontHookEnabled: Boolean,
        userId: Int,
    ): String =
        buildTargetCommand(
            packageName,
            fontScalePercent,
            mode,
            hyperOsNativeFontHookEnabled,
            userId
        )

    @JvmStatic
    fun buildClearTargetCommandForTest(packageName: String, userId: Int): String =
        buildClearTargetCommand(packageName, userId)

    @JvmStatic
    fun buildClearFontScaleCommandForTest(packageName: String, userId: Int): String =
        buildClearFontScaleCommand(packageName, userId)

    @JvmStatic
    fun buildTypefaceCommandForTest(packageName: String, typefaceId: String?, userId: Int): String =
        buildTypefaceCommand(packageName, typefaceId, userId)

    internal fun buildTargetCommand(
        packageName: String,
        fontScalePercent: Int,
        mode: String?,
        hyperOsNativeFontHookEnabled: Boolean,
        userId: Int,
    ): String {
        val normalizedMode = FontApplyMode.normalize(mode)
        val enabled = fontScalePercent > 0 && FontApplyMode.isEnabled(normalizedMode)
        val systemEmulationValue =
            if (enabled && FontApplyMode.SYSTEM_EMULATION == normalizedMode) {
                fontScalePercent
            } else 0
        // forcefont.* is the live override consumed by HyperOS native proxies and by
        // legacy field rewrite. It must be written once with the final semantic value.
        val forceFontValue = if (enabled &&
            (FontApplyMode.FIELD_REWRITE == normalizedMode || hyperOsNativeFontHookEnabled)
        ) fontScalePercent else 0
        val compatMode = if (enabled) normalizedMode else FontApplyMode.OFF
        return buildSetCommand(
            HyperOsFlutterFontBridge.compatFontPropertyNameForPackage(packageName, userId),
            systemEmulationValue,
        ) + "; " + buildSetCommand(
            HyperOsFlutterFontBridge.persistentCompatFontPropertyNameForPackage(
                packageName,
                userId
            ),
            systemEmulationValue,
        ) + "; " + buildSetCommand(
            HyperOsFlutterFontBridge.compatFontModePropertyNameForPackage(packageName, userId),
            compatMode,
        ) + "; " + buildSetCommand(
            HyperOsFlutterFontBridge.persistentCompatFontModePropertyNameForPackage(
                packageName,
                userId
            ),
            compatMode,
        ) + "; " + buildSetCommand(
            HyperOsFlutterFontBridge.forcePropertyNameForPackage(packageName, userId),
            forceFontValue,
        ) + "; " + buildSetCommand(
            HyperOsFlutterFontBridge.persistentForcePropertyNameForPackage(packageName, userId),
            forceFontValue,
        )
    }

    internal fun buildClearTargetCommand(packageName: String, userId: Int) =
        buildClearFontScaleCommand(packageName, userId) + "; " + buildTypefaceCommand(
            packageName,
            null,
            userId
        )

    internal fun buildClearFontScaleCommand(packageName: String, userId: Int) =
        buildSetCommand(HyperOsFlutterFontBridge.propertyNameForPackage(packageName, userId), 0) +
                "; " + buildSetCommand(
            HyperOsFlutterFontBridge.rustBinaryPropertyNameForPackage(
                packageName, userId
            ), 0
        ) +
                "; " + buildTargetCommand(packageName, 0, FontApplyMode.OFF, false, userId)

    internal fun buildTypefaceCommand(
        packageName: String,
        typefaceId: String?,
        userId: Int
    ): String {
        val value = if (typefaceId.isNullOrBlank()) "0" else typefaceId.trim()
        return buildSetCommand(
            HyperOsFlutterFontBridge.typefacePropertyNameForPackage(packageName, userId),
            value
        ) +
                "; " + buildSetCommand(
            HyperOsFlutterFontBridge.persistentTypefacePropertyNameForPackage(packageName, userId),
            value,
        )
    }

    private fun buildSetCommand(property: String, value: Int) =
        buildSetCommand(property, value.toString())

    private fun buildSetCommand(property: String, value: String) =
        "setprop ${shellQuote(property)} ${shellQuote(value)}"

    private fun shellQuote(value: String?): String =
        if (value.isNullOrEmpty()) "''" else "'${value.replace("'", "'\\''")}'"
}
