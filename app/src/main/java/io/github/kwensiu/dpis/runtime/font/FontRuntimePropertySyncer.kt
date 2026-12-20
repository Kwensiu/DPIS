package io.github.kwensiu.dpis.runtime.font

import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.fonts.hookdomain.Decision
import io.github.kwensiu.dpis.fonts.runtime.FontApplyMode
import io.github.kwensiu.dpis.runtime.transport.RootCommandRunner

object FontRuntimePropertySyncer {
    @JvmStatic
    fun publishTargetAsync(
        packageName: String?,
        fontScalePercent: Int,
        mode: String?,
        hyperOsNativeFontHookEnabled: Boolean,
        userId: Int,
    ) {
        if (packageName.isNullOrBlank() || fontScalePercent <= 0) return
        Thread(
            {
                runRootCommand(
                    buildTargetCommand(
                        packageName,
                        fontScalePercent,
                        mode,
                        hyperOsNativeFontHookEnabled,
                        userId,
                    ),
                )
            },
            "DPIS-font-runtime-property-publisher",
        ).apply { isDaemon = true }.start()
    }

    @JvmStatic
    fun publishTypefaceTargetAsync(packageName: String?, typefaceId: String?, userId: Int) {
        if (packageName.isNullOrBlank()) return
        Thread(
            { runRootCommand(buildTypefaceCommand(packageName, typefaceId, userId)) },
            "DPIS-typeface-runtime-property-publisher",
        ).apply { isDaemon = true }.start()
    }

    @JvmStatic
    fun clearTargetAsync(packageName: String?, userId: Int) {
        if (packageName.isNullOrBlank()) return
        Thread(
            { runRootCommand(buildClearTargetCommand(packageName, userId)) },
            "DPIS-font-runtime-property-cleaner",
        ).apply { isDaemon = true }.start()
    }

    @JvmStatic
    fun clearFontScaleTargetAsync(packageName: String?, userId: Int) {
        if (packageName.isNullOrBlank()) return
        Thread(
            { runRootCommand(buildClearFontScaleCommand(packageName, userId)) },
            "DPIS-font-scale-runtime-property-cleaner",
        ).apply { isDaemon = true }.start()
    }

    @JvmStatic
    fun syncConfiguredTargetsAsync(store: DpisConfigStore?) {
        if (store == null) return
        Thread({ syncConfiguredTargets(store) }, "DPIS-font-runtime-property-syncer")
            .apply { isDaemon = true }.start()
    }

    @JvmStatic
    fun syncConfiguredTargets(store: DpisConfigStore?) {
        if (store == null) return
        buildConfiguredTargetsCommand(store).takeIf { it.isNotEmpty() }?.let(::runRootCommand)
    }

    @JvmStatic
    fun syncTarget(packageName: String?, store: DpisConfigStore?) {
        if (packageName.isNullOrBlank() || store == null) return
        runRootCommand(buildTargetCommands(packageName, store))
    }

    @JvmStatic
    fun syncTargetForRestart(
        packageName: String,
        store: DpisConfigStore,
        deadlineNanos: Long,
    ): RootCommandRunner.TimedResult {
        val command = buildTargetCommands(packageName, store)
        val remainingMillis = java.util.concurrent.TimeUnit.NANOSECONDS
            .toMillis(deadlineNanos - System.nanoTime())
        return RootCommandRunner.runWithTimeout("set -e\n$command", remainingMillis)
    }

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
        ) + "; " + buildBestEffortSetCommand(
            HyperOsFlutterFontBridge.persistentCompatFontPropertyNameForPackage(
                packageName,
                userId
            ),
            systemEmulationValue,
        ) + "; " + buildSetCommand(
            HyperOsFlutterFontBridge.compatFontModePropertyNameForPackage(packageName, userId),
            compatMode,
        ) + "; " + buildBestEffortSetCommand(
            HyperOsFlutterFontBridge.persistentCompatFontModePropertyNameForPackage(
                packageName,
                userId
            ),
            compatMode,
        ) + "; " + buildSetCommand(
            HyperOsFlutterFontBridge.forcePropertyNameForPackage(packageName, userId),
            forceFontValue,
        ) + "; " + buildBestEffortSetCommand(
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

    private fun buildTargetCommands(packageName: String, store: DpisConfigStore): String {
        val userId = store.packageConfigOwnerUserId()
        val enabled = store.isTargetDpisEnabled(packageName)
        val fontScalePercent = if (enabled) store.getTargetFontScalePercent(packageName) else null
        val mode = if (fontScalePercent != null) {
            store.getTargetFontApplyMode(packageName)
        } else {
            FontApplyMode.OFF
        }
        val fontScale = buildTargetCommand(
            packageName,
            fontScalePercent ?: 0,
            mode,
            fontScalePercent != null && Decision.isHyperOsNativeFlutterEnabled(store, packageName),
            userId,
        )
        val typeface = buildTypefaceCommand(
            packageName,
            if (enabled) store.getTargetTypefaceId(packageName) else null,
            userId,
        )
        return "$fontScale; $typeface"
    }

    private fun buildConfiguredTargetsCommand(store: DpisConfigStore): String =
        store.getConfiguredPackages()
            .filterNotNull()
            .filter(String::isNotBlank)
            .joinToString("; ") { buildTargetCommands(it, store) }

    private fun runRootCommand(command: String) = RootCommandRunner.run(command)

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
                "; " + buildBestEffortSetCommand(
            HyperOsFlutterFontBridge.persistentTypefacePropertyNameForPackage(packageName, userId),
            value,
        )
    }


    private fun buildSetCommand(property: String, value: Int) =
        buildSetCommand(property, value.toString())

    private fun buildSetCommand(property: String, value: String) =
        "setprop ${shellQuote(property)} ${shellQuote(value)}"

    private fun buildBestEffortSetCommand(property: String, value: Int) =
        "${buildSetCommand(property, value)} || true"

    private fun buildBestEffortSetCommand(property: String, value: String) =
        "${buildSetCommand(property, value)} || true"

    private fun shellQuote(value: String?): String =
        if (value.isNullOrEmpty()) "''" else "'${value.replace("'", "'\\''")}'"
}
