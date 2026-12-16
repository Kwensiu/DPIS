package io.github.kwensiu.dpis.runtime.font

import android.util.DisplayMetrics
import io.github.kwensiu.dpis.BuildConfig
import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.diagnostics.DpisLog
import io.github.kwensiu.dpis.fonts.hookdomain.Arbitration
import io.github.kwensiu.dpis.runtime.font.FlutterClassLoaderHooks.installApplicationAttachClassLoaderHook
import io.github.kwensiu.dpis.runtime.font.FlutterClassLoaderHooks.installApplicationCreateClassLoaderHook
import io.github.kwensiu.dpis.runtime.font.FlutterClassLoaderHooks.installBaseDexFindClassHook
import io.github.kwensiu.dpis.runtime.font.FlutterClassLoaderHooks.installContentProviderAttachClassLoaderHook
import io.github.kwensiu.dpis.runtime.font.FlutterClassLoaderHooks.installLoadedApkClassLoaderHook
import io.github.kwensiu.dpis.runtime.font.FlutterClassLoaderHooks.installLoadedClassHook
import io.github.kwensiu.dpis.runtime.font.FlutterHookDiagnostics.bridgeProbe
import io.github.kwensiu.dpis.runtime.font.FlutterSemanticHooks.tryHookFlutterFragment
import io.github.kwensiu.dpis.runtime.font.FlutterSemanticHooks.tryHookFlutterJni
import io.github.kwensiu.dpis.runtime.font.FlutterSemanticHooks.tryHookFlutterView
import io.github.kwensiu.dpis.runtime.font.FlutterSemanticHooks.tryHookMessageBuilder
import io.github.kwensiu.dpis.runtime.font.FlutterSemanticHooks.tryHookSettingsChannel
import io.github.kwensiu.dpis.runtime.font.FlutterSettingsMessage.FLUTTER_JNI_CLASS
import io.github.kwensiu.dpis.runtime.font.FlutterSettingsMessage.cloneWithTargetScaledDensity
import io.github.kwensiu.dpis.runtime.font.FlutterSettingsMessage.isFlutterEngineTypeName
import io.github.kwensiu.dpis.runtime.font.FlutterSettingsMessage.isFlutterFragmentClass
import io.github.kwensiu.dpis.runtime.font.FlutterSettingsMessage.isFlutterJniClass
import io.github.kwensiu.dpis.runtime.font.FlutterSettingsMessage.isFlutterViewClass
import io.github.kwensiu.dpis.runtime.font.FlutterSettingsMessage.isMessageBuilderClass
import io.github.kwensiu.dpis.runtime.font.FlutterSettingsMessage.isPlatformMessageDispatchMethod
import io.github.kwensiu.dpis.runtime.font.FlutterSettingsMessage.isSetDisplayMetricsMethod
import io.github.kwensiu.dpis.runtime.font.FlutterSettingsMessage.isSetTextScaleFactorMethod
import io.github.kwensiu.dpis.runtime.font.FlutterSettingsMessage.isSettingsChannelClass
import io.github.kwensiu.dpis.runtime.font.FlutterSettingsMessage.replaceSettingsTextScaleFactor
import io.github.kwensiu.dpis.runtime.font.FlutterTypefaceOverlay.hookFlutterTypefaceProbeMethods
import io.github.kwensiu.dpis.runtime.font.FlutterViewDiscovery.installFlutterViewAttachBridge
import io.github.kwensiu.dpis.runtime.font.FlutterViewDiscovery.probeClassLoaderCapability
import io.github.kwensiu.dpis.runtime.hooks.HookBackend
import java.lang.reflect.Method
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicBoolean

@Suppress("TooManyFunctions") // Includes the existing Java test entry points.
object FlutterSettingsFontHookInstaller {
    internal const val EPSILON = 0.0001f
    private const val PERCENT_PER_UNIT = 100.0f
    private val appClassLoaderRetryAttempted = AtomicBoolean()

    @Volatile
    private var storedXposed: HookBackend? = null

    @Volatile
    private var storedStore: DpisConfigStore? = null

    @Volatile
    private var storedDomainPlan: Arbitration.FontDomainPlan? = null

    @Volatile
    private var storedPackageName: String? = null

    fun resetForHotReload() {
        appClassLoaderRetryAttempted.set(false)
        storedXposed = null
        storedStore = null
        storedDomainPlan = null
        storedPackageName = null
        FlutterClassLoaderHooks.resetForHotReload()
        FlutterViewDiscovery.resetForHotReload()
        FlutterSemanticHooks.resetForHotReload()
        FlutterTypefaceOverlay.resetForHotReload()
    }

    @Suppress("ComplexCondition", "ReturnCount") // Keep the distinct diagnostic exits and one-shot retry order.
    fun retryWithAppClassLoader(
        xposed: HookBackend?,
        packageName: String,
        store: DpisConfigStore?,
        domainPlan: Arbitration.FontDomainPlan?,
        appClassLoader: ClassLoader?,
    ) {
        val flutterSettingsEnabled = domainPlan?.flutterSettingsEnabled == true
        bridgeProbe(
            "DPIS_FONT flutter-retry-inner enter: package=$packageName" +
                ", xposed=${xposed != null}, store=${store != null}, classLoader=$appClassLoader" +
                ", domainPlan=${domainPlan != null}, flutterSettings=$flutterSettingsEnabled",
        )
        if (xposed == null || store == null || appClassLoader == null || !flutterSettingsEnabled) {
            bridgeProbe("DPIS_FONT flutter-retry-inner exit: null guard failed")
            return
        }
        if (!appClassLoaderRetryAttempted.compareAndSet(false, true)) {
            bridgeProbe("DPIS_FONT flutter-retry-inner exit: already attempted")
            return
        }
        val targetPercent = FontScaleOverride.resolveActiveAppTargetPercent(store, packageName)
        if (targetPercent == null) {
            bridgeProbe("DPIS_FONT flutter-retry-inner exit: inactive scale")
            return
        }
        val targetScale = targetPercent / PERCENT_PER_UNIT
        bridgeProbe(
            "DPIS_FONT Flutter semantic app-classloader retry: package=$packageName" +
                ", classloader=$appClassLoader, percent=$targetPercent, targetScale=$targetScale",
        )
        probeClassLoaderCapability(appClassLoader, packageName)
        tryHookMessageBuilder(xposed, packageName, targetScale, targetPercent, appClassLoader)
        tryHookSettingsChannel(packageName, targetScale, targetPercent, appClassLoader)
        tryHookFlutterView(xposed, packageName, targetScale, targetPercent, appClassLoader)
        tryHookFlutterFragment(xposed, packageName, targetScale, targetPercent, appClassLoader)
        tryHookFlutterJni(xposed, packageName, targetScale, targetPercent, appClassLoader)
    }

    // Probing optional Flutter classes must not break app startup.
    @Suppress("ComplexCondition", "TooGenericExceptionCaught")
    fun installTypefaceProbe(
        xposed: HookBackend?,
        packageName: String?,
        appClassLoader: ClassLoader?,
        replacementFontPath: String?,
    ) {
        if (xposed == null || packageName.isNullOrBlank() || appClassLoader == null ||
            replacementFontPath.isNullOrBlank()
        ) {
            return
        }
        if (!BuildConfig.DEBUG && !DpisLog.isLoggingEnabled()) {
            DpisLog.i("DPIS_FONT Flutter typeface probe skipped: package=$packageName, reason=diagnostics-disabled")
            return
        }
        try {
            val flutterJniClass = Class.forName(FLUTTER_JNI_CLASS, false, appClassLoader)
            hookFlutterTypefaceProbeMethods(xposed, packageName, flutterJniClass, replacementFontPath)
        } catch (_: ClassNotFoundException) {
            bridgeProbe(
                "DPIS_FONT Flutter typeface probe class not found: package=$packageName, classLoader=$appClassLoader",
            )
        } catch (throwable: Throwable) {
            DpisLog.e("DPIS_FONT Flutter typeface probe failed for $packageName", throwable)
        }
    }

    @JvmStatic
    @Suppress("ComplexCondition") // Report all missing inputs in the same diagnostic.
    fun callRetryWithClassLoader(
        classLoader: ClassLoader?,
        source: String?,
    ) {
        val xposed = storedXposed
        val store = storedStore
        val domainPlan = storedDomainPlan
        val packageName = storedPackageName
        if (xposed == null || store == null || domainPlan == null || packageName == null) {
            bridgeProbe(
                "DPIS_FONT app-classloader-source: $source retry SKIPPED: stored refs null" +
                    ", xposed=${xposed != null}, store=${store != null}" +
                    ", domainPlan=${domainPlan != null}, packageName=$packageName",
            )
            return
        }
        bridgeProbe(
            "DPIS_FONT app-classloader-source: $source calling retryWithAppClassLoader" +
                ", classloader=$classLoader, package=$packageName",
        )
        retryWithAppClassLoader(xposed, packageName, store, domainPlan, classLoader)
    }

    @Suppress("ReturnCount") // Keep each unavailable dependency visible in diagnostics.
    fun install(
        xposed: HookBackend?,
        packageName: String?,
        store: DpisConfigStore?,
        domainPlan: Arbitration.FontDomainPlan?,
    ) {
        DpisLog.i(
            "DPIS_FONT Flutter settings install entry: package=$packageName" +
                ", hasXposed=${xposed != null}, hasStore=${store != null}" +
                ", hasDomainPlan=${domainPlan != null}, flutterSettings=${domainPlan?.flutterSettingsEnabled == true}",
        )
        if (xposed == null) {
            DpisLog.i("DPIS_FONT Flutter settings install skipped: missing xposed for $packageName")
            return
        }
        if (store == null) {
            DpisLog.i("DPIS_FONT Flutter settings install skipped: missing store for $packageName")
            return
        }
        if (domainPlan == null || !domainPlan.flutterSettingsEnabled) {
            DpisLog.i("DPIS_FONT Flutter settings install skipped: disabled domain for $packageName")
            return
        }
        val targetPercent = FontScaleOverride.resolveActiveAppTargetPercent(store, packageName!!)
        if (targetPercent == null) {
            DpisLog.i("DPIS_FONT Flutter settings install skipped: inactive target for $packageName")
            return
        }
        val targetScale = targetPercent / PERCENT_PER_UNIT
        val target = "package=$packageName, percent=$targetPercent, targetScale=$targetScale"
        DpisLog.i("DPIS_FONT Flutter settings install active: $target")
        bridgeProbe("DPIS_FONT Flutter semantic install active: $target")
        storedXposed = xposed
        storedStore = store
        storedDomainPlan = domainPlan
        storedPackageName = packageName
        installLoadedApkClassLoaderHook(xposed, packageName, targetScale, targetPercent)
        installContentProviderAttachClassLoaderHook(xposed, packageName, targetScale, targetPercent)
        installApplicationAttachClassLoaderHook(xposed, packageName, targetScale, targetPercent)
        installApplicationCreateClassLoaderHook(xposed, packageName, targetScale, targetPercent)
        installLoadedClassHook(xposed, packageName, targetScale, targetPercent)
        installBaseDexFindClassHook(xposed, packageName, targetScale, targetPercent)
        installSemanticHooks(xposed, packageName, targetScale, targetPercent)
        installFlutterViewAttachBridge(xposed, packageName, targetScale, targetPercent)
    }

    private fun installSemanticHooks(
        xposed: HookBackend,
        packageName: String,
        targetScale: Float,
        targetPercent: Int,
    ) {
        tryHookMessageBuilder(
            xposed,
            packageName,
            targetScale,
            targetPercent,
            Thread.currentThread().contextClassLoader,
        )
        tryHookMessageBuilder(xposed, packageName, targetScale, targetPercent, ClassLoader.getSystemClassLoader())
        tryHookSettingsChannel(packageName, targetScale, targetPercent, Thread.currentThread().contextClassLoader)
        tryHookSettingsChannel(packageName, targetScale, targetPercent, ClassLoader.getSystemClassLoader())
        tryHookFlutterView(xposed, packageName, targetScale, targetPercent, Thread.currentThread().contextClassLoader)
        tryHookFlutterView(xposed, packageName, targetScale, targetPercent, ClassLoader.getSystemClassLoader())
        tryHookFlutterFragment(
            xposed,
            packageName,
            targetScale,
            targetPercent,
            Thread.currentThread().contextClassLoader,
        )
        tryHookFlutterFragment(xposed, packageName, targetScale, targetPercent, ClassLoader.getSystemClassLoader())
        tryHookFlutterJni(xposed, packageName, targetScale, targetPercent, Thread.currentThread().contextClassLoader)
        tryHookFlutterJni(xposed, packageName, targetScale, targetPercent, ClassLoader.getSystemClassLoader())
    }

    @JvmStatic
    fun cloneWithTargetScaledDensityForTest(
        metrics: DisplayMetrics,
        targetFontScale: Float,
    ): DisplayMetrics = cloneWithTargetScaledDensity(metrics, targetFontScale)

    @JvmStatic fun isMessageBuilderClassForTest(className: String?): Boolean = isMessageBuilderClass(className)

    @JvmStatic fun isSettingsChannelClassForTest(className: String?): Boolean = isSettingsChannelClass(className)

    @JvmStatic fun isSettingsMessageBuilderClassForTest(className: String?): Boolean = isMessageBuilderClass(className)

    @JvmStatic fun isFlutterViewClassForTest(className: String?): Boolean = isFlutterViewClass(className)

    @JvmStatic fun isFlutterFragmentClassForTest(className: String?): Boolean = isFlutterFragmentClass(className)

    @JvmStatic fun isFlutterJniClassForTest(className: String?): Boolean = isFlutterJniClass(className)

    @JvmStatic fun isFlutterEngineTypeNameForTest(className: String?): Boolean = isFlutterEngineTypeName(className)

    @JvmStatic fun isSetTextScaleFactorMethodForTest(method: Method?): Boolean = isSetTextScaleFactorMethod(method)

    @JvmStatic fun isSetDisplayMetricsMethodForTest(method: Method?): Boolean = isSetDisplayMetricsMethod(method)

    @JvmStatic
    fun isPlatformMessageDispatchMethodForTest(method: Method?): Boolean = isPlatformMessageDispatchMethod(method)

    @JvmStatic
    fun replaceSettingsTextScaleFactorForTest(
        buffer: ByteBuffer?,
        position: Int,
        targetFontScale: Float,
    ): ByteBuffer? = replaceSettingsTextScaleFactor(buffer, position, targetFontScale)
}
