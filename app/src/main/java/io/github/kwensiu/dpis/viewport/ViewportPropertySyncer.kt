package io.github.kwensiu.dpis.viewport

object ViewportPropertySyncer {
    @JvmStatic
    fun buildSetCommandForTest(property: String, widthDp: Int) = buildSetCommand(property, widthDp)

    @JvmStatic
    fun buildCompatConfigCommandForTest(packageName: String, widthDp: Int, mode: String) =
        buildCompatConfigCommand(packageName, ViewportTargetSpec.absoluteDp(widthDp), mode, 0)

    @JvmStatic
    fun buildCompatConfigCommandForTest(
        packageName: String,
        targetSpec: ViewportTargetSpec,
        mode: String,
        userId: Int,
    ) = buildCompatConfigCommand(packageName, targetSpec, mode, userId)

    internal fun buildCompatConfigCommand(
        packageName: String,
        targetSpec: ViewportTargetSpec,
        mode: String?,
        userId: Int,
    ): String {
        val enc = ViewportPropertyProjection.encode(targetSpec, mode)
        fun pair(property: String, persistent: String, value: String) =
            "${buildSetCommand(property, value)}; ${buildSetCommand(persistent, value)}"
        return listOf(
            pair(
                ViewportPropertyBridge.propertyNameForPackage(packageName, userId),
                ViewportPropertyBridge.persistentPropertyNameForPackage(packageName, userId),
                enc.systemEmulationValue.toString()
            ),
            pair(
                ViewportPropertyBridge.targetTypePropertyNameForPackage(packageName, userId),
                ViewportPropertyBridge.persistentTargetTypePropertyNameForPackage(
                    packageName,
                    userId
                ),
                enc.targetType
            ),
            pair(
                ViewportPropertyBridge.scalePropertyNameForPackage(packageName, userId),
                ViewportPropertyBridge.persistentScalePropertyNameForPackage(packageName, userId),
                enc.scaleMilliPercent.toString()
            ),
            pair(
                ViewportPropertyBridge.compatConfigPropertyNameForPackage(packageName, userId),
                ViewportPropertyBridge.persistentCompatConfigPropertyNameForPackage(
                    packageName,
                    userId
                ),
                enc.compatConfigValue.toString()
            ),
            pair(
                ViewportPropertyBridge.compatModePropertyNameForPackage(packageName, userId),
                ViewportPropertyBridge.persistentCompatModePropertyNameForPackage(
                    packageName,
                    userId
                ),
                enc.compatMode
            ),
        ).joinToString("; ")
    }

    internal fun buildClearCommand(packageName: String, userId: Int) =
        buildCompatConfigCommand(
            packageName,
            ViewportTargetSpec.off(),
            ViewportApplyMode.OFF,
            userId
        )

    private fun buildSetCommand(property: String, widthDp: Int) =
        buildSetCommand(property, widthDp.toString())

    private fun buildSetCommand(property: String, value: String) =
        "setprop ${shellQuote(property)} ${shellQuote(value)}"

    private fun shellQuote(value: String) =
        if (value.isEmpty()) "''" else "'${value.replace("'", "'\\''")}'"
}
