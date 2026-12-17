package io.github.kwensiu.dpis.runtime.resources

import android.content.res.Configuration
import android.util.DisplayMetrics
import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.diagnostics.DpisLog
import io.github.kwensiu.dpis.hooks.HookRuntimePolicy
import io.github.kwensiu.dpis.runtime.ProcessScopedInstallGate
import io.github.kwensiu.dpis.runtime.hooks.HookBackend
import io.github.kwensiu.dpis.runtime.probe.CallerTrace
import io.github.kwensiu.dpis.viewport.DensityOverride
import io.github.kwensiu.dpis.viewport.TargetViewportWidthResolver
import io.github.kwensiu.dpis.viewport.ViewportModePolicy
import io.github.kwensiu.dpis.viewport.ViewportOverride
import io.github.kwensiu.dpis.viewport.VirtualDisplayOverride
import java.util.concurrent.atomic.AtomicInteger

object ResourcesProbeHookInstaller {
    private const val MAX_LOGS_PER_METHOD = 8
    private val displayMetricsLogCount = AtomicInteger()
    private val configurationLogCount = AtomicInteger()

    @Volatile
    private var targetPackageName: String? = null

    @Volatile
    private var configStore: DpisConfigStore? = null

    @Volatile
    private var runtimePolicy: HookRuntimePolicy? = null

    @Volatile
    private var probeHooksEnabled = false
    private val displayMetricsFallback: (DisplayMetrics) -> DisplayMetrics = { metrics ->
        if (probeHooksEnabled) maybeOverrideDisplayMetrics(metrics) else metrics
    }

    @Volatile
    private var installedPid = -1

    @JvmStatic
    fun resetForHotReload() = synchronized(this) {
        installedPid = -1
        targetPackageName = null
        configStore = null
        runtimePolicy = null
        probeHooksEnabled = false
    }

    @JvmStatic
    @Throws(ReflectiveOperationException::class)
    fun install(xposed: HookBackend, packageName: String?, store: DpisConfigStore?) {
        install(xposed, packageName, store, HookRuntimePolicy.fromStore(store))
    }

    @JvmStatic
    @Throws(ReflectiveOperationException::class)
    fun install(
        xposed: HookBackend,
        packageName: String?,
        store: DpisConfigStore?,
        policy: HookRuntimePolicy?,
        probeHooksEnabled: Boolean = policy?.probeHooksEnabled == true,
    ) {
        installForProcess(
            xposed = xposed,
            packageName = packageName,
            store = store,
            policy = policy,
            currentProcessId = ProcessScopedInstallGate.currentPid(),
            probeHooksEnabled = probeHooksEnabled,
        )
    }

    internal fun installForProcess(
        xposed: HookBackend,
        packageName: String?,
        store: DpisConfigStore?,
        policy: HookRuntimePolicy?,
        currentProcessId: Int,
        probeHooksEnabled: Boolean = policy?.probeHooksEnabled == true,
    ) {
        synchronized(this) {
            if (ProcessScopedInstallGate.isInstalledForProcess(installedPid, currentProcessId)) {
                targetPackageName = packageName ?: targetPackageName
                configStore = store ?: configStore
                runtimePolicy = policy ?: runtimePolicy
                this.probeHooksEnabled = probeHooksEnabled
                return
            }
            targetPackageName = packageName
            configStore = store
            runtimePolicy = policy
            this.probeHooksEnabled = probeHooksEnabled
            val resourcesClass = Class.forName(
                "android.content.res.Resources",
                false,
                ClassLoader.getSystemClassLoader(),
            )
            val getDisplayMetricsMethod = resourcesClass.getDeclaredMethod("getDisplayMetrics")
            xposed.hook(getDisplayMetricsMethod)
                .setExceptionMode(HookBackend.ExceptionMode.PROTECTIVE)
                .intercept { chain ->
                    var result = chain.proceed()
                    if (result is DisplayMetrics) {
                        result = DisplayMetricsProviderRegistry.select(
                            targetPackageName,
                            result,
                            displayMetricsFallback,
                        )
                        if (this@ResourcesProbeHookInstaller.probeHooksEnabled &&
                            displayMetricsLogCount.incrementAndGet() <= MAX_LOGS_PER_METHOD
                        ) {
                            DpisLog.i(appendCaller(buildDisplayMetricsLog(result)))
                        }
                    }
                    result
                }
            if (probeHooksEnabled) {
                val getConfigurationMethod = resourcesClass.getDeclaredMethod("getConfiguration")
                xposed.hook(getConfigurationMethod)
                    .setExceptionMode(HookBackend.ExceptionMode.PROTECTIVE)
                    .intercept { chain ->
                        var result = chain.proceed()
                        if (result is Configuration) {
                            val overridden = maybeOverrideConfiguration(result)
                            if (overridden !== result) result = overridden
                            if (configurationLogCount.incrementAndGet() <= MAX_LOGS_PER_METHOD) {
                                DpisLog.i(appendCaller(buildConfigurationLog(result)))
                            }
                        }
                        result
                    }
            }
            installedPid = currentProcessId
            if (probeHooksEnabled) DpisLog.i("Resources probe hook ready")
        }
    }


    @JvmStatic
    // Preserve Android's actual framework scaledDensity field in probe metrics.
    @Suppress("DEPRECATION")
    fun createOverriddenDisplayMetrics(
        metrics: DisplayMetrics?,
        targetWidthDp: Int,
        fontScale: Float,
    ): DisplayMetrics? {
        if (metrics == null || targetWidthDp <= 0 || metrics.densityDpi <= 0) return metrics
        val sourceWidthDp =
            maxOf(1, kotlin.math.round(metrics.widthPixels * 160f / metrics.densityDpi).toInt())
        val sourceHeightDp =
            maxOf(1, kotlin.math.round(metrics.heightPixels * 160f / metrics.densityDpi).toInt())
        val result = VirtualDisplayOverride.derive(
            sourceWidthDp, sourceHeightDp, minOf(sourceWidthDp, sourceHeightDp),
            metrics.densityDpi, metrics.widthPixels, metrics.heightPixels, targetWidthDp,
        ) ?: return metrics
        return DisplayMetrics().apply {
            widthPixels = metrics.widthPixels
            heightPixels = metrics.heightPixels
            densityDpi = result.densityDpi
            density = DensityOverride.densityFromDpi(result.densityDpi)
            scaledDensity = DensityOverride.scaledDensityFrom(result.densityDpi, fontScale)
            xdpi = metrics.xdpi
            ydpi = metrics.ydpi
        }
    }

    @JvmStatic
    fun createOverriddenConfiguration(
        configuration: Configuration?,
        targetWidthDp: Int,
    ): Configuration? {
        if (configuration == null || targetWidthDp <= 0) return configuration
        val result = ViewportOverride.derive(configuration, targetWidthDp) ?: return configuration
        return Configuration(configuration).also { ViewportOverride.apply(it, result) }
    }

    // Probe output uses the actual framework metric field after emulation.
    @Suppress("DEPRECATION")
    private fun maybeOverrideDisplayMetrics(metrics: DisplayMetrics): DisplayMetrics {
        val targetWidthDp =
            TargetViewportWidthResolver.resolve(configStore, targetPackageName) ?: return metrics
        val fontScale = if (metrics.density > 0) metrics.scaledDensity / metrics.density else 1.0f
        return createOverriddenDisplayMetrics(metrics, targetWidthDp, fontScale) ?: metrics
    }

    private fun maybeOverrideConfiguration(configuration: Configuration): Configuration {
        val targetWidthDp = TargetViewportWidthResolver.resolve(configStore, targetPackageName)
        if (targetWidthDp == null || !ViewportModePolicy.shouldApplyConfigurationOverride(
                runtimePolicy,
                configStore,
                targetPackageName,
            )
        ) return configuration
        return createOverriddenConfiguration(configuration, targetWidthDp) ?: configuration
    }

    @JvmStatic
    // Diagnostic output reports the actual framework metric field.
    @Suppress("DEPRECATION")
    fun buildDisplayMetricsLog(metrics: DisplayMetrics): String =
        "Resources probe(getDisplayMetrics): widthPx=${metrics.widthPixels}, heightPx=${metrics.heightPixels}, " +
                "densityDpi=${metrics.densityDpi}, density=${metrics.density}, scaledDensity=${metrics.scaledDensity}"

    @JvmStatic
    fun buildConfigurationLog(configuration: Configuration): String =
        "Resources probe(getConfiguration): widthDp=${configuration.screenWidthDp}, " +
                "heightDp=${configuration.screenHeightDp}, smallestWidthDp=${configuration.smallestScreenWidthDp}, " +
                "densityDpi=${configuration.densityDpi}"

    private fun appendCaller(message: String): String {
        val caller = CallerTrace.capture(targetPackageName) ?: return message
        return "$message, caller=$caller"
    }
}
