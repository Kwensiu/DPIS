package io.github.kwensiu.dpis.quirks

import io.github.kwensiu.dpis.appconfig.WechatDpiConfig

internal object WechatDpiPropertySyncer {
    fun buildDpiCommand(packageName: String, dpi: Int?, userId: Int): String {
        val value = WechatDpiConfig.normalize(dpi)?.toString() ?: "0"
        return buildSetCommandPair(
            WechatDpiPropertyBridge.propertyNameForPackage(packageName, userId),
            WechatDpiPropertyBridge.persistentPropertyNameForPackage(packageName, userId),
            value,
        )
    }

    private fun buildSetCommand(property: String, value: String): String =
        "setprop ${shellQuote(property)} ${shellQuote(value)}"

    private fun buildSetCommandPair(
        property: String,
        persistentProperty: String,
        value: String
    ): String =
        "${buildSetCommand(property, value)}; ${buildSetCommand(persistentProperty, value)} || true"

    private fun shellQuote(value: String?): String =
        if (value.isNullOrEmpty()) "''" else "'${value.replace("'", "'\\''")}'"
}
