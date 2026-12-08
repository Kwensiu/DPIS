package com.dpis.module.runtime.font;

import static com.dpis.module.runtime.font.FlutterClassLoaderHooks.installApplicationAttachClassLoaderHook;
import static com.dpis.module.runtime.font.FlutterClassLoaderHooks.installApplicationCreateClassLoaderHook;
import static com.dpis.module.runtime.font.FlutterClassLoaderHooks.installBaseDexFindClassHook;
import static com.dpis.module.runtime.font.FlutterClassLoaderHooks.installContentProviderAttachClassLoaderHook;
import static com.dpis.module.runtime.font.FlutterClassLoaderHooks.installLoadedApkClassLoaderHook;
import static com.dpis.module.runtime.font.FlutterClassLoaderHooks.installLoadedClassHook;
import static com.dpis.module.runtime.font.FlutterHookDiagnostics.bridgeProbe;
import static com.dpis.module.runtime.font.FlutterSemanticHooks.tryHookFlutterFragment;
import static com.dpis.module.runtime.font.FlutterSemanticHooks.tryHookFlutterJni;
import static com.dpis.module.runtime.font.FlutterSemanticHooks.tryHookFlutterView;
import static com.dpis.module.runtime.font.FlutterSemanticHooks.tryHookMessageBuilder;
import static com.dpis.module.runtime.font.FlutterSemanticHooks.tryHookSettingsChannel;
import static com.dpis.module.runtime.font.FlutterSettingsMessage.FLUTTER_JNI_CLASS;
import static com.dpis.module.runtime.font.FlutterSettingsMessage.cloneWithTargetScaledDensity;
import static com.dpis.module.runtime.font.FlutterSettingsMessage.isFlutterEngineTypeName;
import static com.dpis.module.runtime.font.FlutterSettingsMessage.isFlutterFragmentClass;
import static com.dpis.module.runtime.font.FlutterSettingsMessage.isFlutterJniClass;
import static com.dpis.module.runtime.font.FlutterSettingsMessage.isFlutterViewClass;
import static com.dpis.module.runtime.font.FlutterSettingsMessage.isMessageBuilderClass;
import static com.dpis.module.runtime.font.FlutterSettingsMessage.isPlatformMessageDispatchMethod;
import static com.dpis.module.runtime.font.FlutterSettingsMessage.isSetDisplayMetricsMethod;
import static com.dpis.module.runtime.font.FlutterSettingsMessage.isSetTextScaleFactorMethod;
import static com.dpis.module.runtime.font.FlutterSettingsMessage.isSettingsChannelClass;
import static com.dpis.module.runtime.font.FlutterSettingsMessage.replaceSettingsTextScaleFactor;
import static com.dpis.module.runtime.font.FlutterTypefaceOverlay.hookFlutterTypefaceProbeMethods;
import static com.dpis.module.runtime.font.FlutterViewDiscovery.installFlutterViewAttachBridge;
import static com.dpis.module.runtime.font.FlutterViewDiscovery.probeClassLoaderCapability;

import android.util.DisplayMetrics;

import com.dpis.module.BuildConfig;
import com.dpis.module.config.DpisConfigStore;
import com.dpis.module.diagnostics.DpisLog;
import com.dpis.module.fonts.hookdomain.Arbitration;
import com.dpis.module.runtime.hooks.HookBackend;

import java.lang.reflect.Method;
import java.nio.ByteBuffer;
import java.util.concurrent.atomic.AtomicBoolean;

public final class FlutterSettingsFontHookInstaller {
    static final float EPSILON = 0.0001f;
    private static final AtomicBoolean APP_CLASSLOADER_RETRY_ATTEMPTED = new AtomicBoolean();
    private static volatile HookBackend storedXposed;
    private static volatile DpisConfigStore storedStore;
    private static volatile Arbitration.FontDomainPlan storedDomainPlan;
    private static volatile String storedPackageName;

    private FlutterSettingsFontHookInstaller() {
    }

    public static void resetForHotReload() {
        APP_CLASSLOADER_RETRY_ATTEMPTED.set(false);
        storedXposed = null;
        storedStore = null;
        storedDomainPlan = null;
        storedPackageName = null;
        FlutterClassLoaderHooks.resetForHotReload();
        FlutterViewDiscovery.resetForHotReload();
        FlutterSemanticHooks.resetForHotReload();
        FlutterTypefaceOverlay.resetForHotReload();
    }

    public static void retryWithAppClassLoader(HookBackend xposed,
                                               String packageName,
                                               DpisConfigStore store,
                                               Arbitration.FontDomainPlan domainPlan,
                                               ClassLoader appClassLoader) {
        bridgeProbe("DPIS_FONT flutter-retry-inner enter: package=" + packageName
                + ", xposed=" + (xposed != null)
                + ", store=" + (store != null)
                + ", classLoader=" + appClassLoader
                + ", domainPlan=" + (domainPlan != null)
                + ", flutterSettings=" + (domainPlan != null && domainPlan.flutterSettingsEnabled));
        if (xposed == null || store == null || appClassLoader == null
                || domainPlan == null || !domainPlan.flutterSettingsEnabled) {
            bridgeProbe("DPIS_FONT flutter-retry-inner exit: null guard failed");
            return;
        }
        if (!APP_CLASSLOADER_RETRY_ATTEMPTED.compareAndSet(false, true)) {
            bridgeProbe("DPIS_FONT flutter-retry-inner exit: already attempted");
            return;
        }
        FontScaleOverride.Result fontScale = FontScaleOverride.resolve(store, packageName, 1.0f);
        if (fontScale.targetPercent == null || fontScale.targetPercent <= 0
                || Math.abs(fontScale.effective - 1.0f) < EPSILON) {
            bridgeProbe("DPIS_FONT flutter-retry-inner exit: inactive scale"
                    + ", targetPercent=" + fontScale.targetPercent
                    + ", effective=" + fontScale.effective);
            return;
        }
        bridgeProbe("DPIS_FONT Flutter semantic app-classloader retry: package=" + packageName
                + ", classloader=" + appClassLoader
                + ", percent=" + fontScale.targetPercent
                + ", targetScale=" + fontScale.effective);
        probeClassLoaderCapability(appClassLoader, packageName);
        tryHookMessageBuilder(xposed, packageName, fontScale.effective, fontScale.targetPercent,
                appClassLoader);
        tryHookSettingsChannel(packageName, fontScale.effective, fontScale.targetPercent,
                appClassLoader);
        tryHookFlutterView(xposed, packageName, fontScale.effective, fontScale.targetPercent,
                appClassLoader);
        tryHookFlutterFragment(xposed, packageName, fontScale.effective, fontScale.targetPercent,
                appClassLoader);
        tryHookFlutterJni(xposed, packageName, fontScale.effective, fontScale.targetPercent,
                appClassLoader);
    }

    public static void installTypefaceProbe(
            HookBackend xposed,
            String packageName,
            ClassLoader appClassLoader,
            String replacementFontPath
    ) {
        if (xposed == null || packageName == null || packageName.isBlank()
                || appClassLoader == null
                || replacementFontPath == null || replacementFontPath.isBlank()) {
            return;
        }
        if (!BuildConfig.DEBUG && !DpisLog.isLoggingEnabled()) {
            DpisLog.i("DPIS_FONT Flutter typeface probe skipped: package="
                    + packageName + ", reason=diagnostics-disabled");
            return;
        }
        try {
            Class<?> flutterJniClass = Class.forName(
                    FLUTTER_JNI_CLASS, false, appClassLoader);
            hookFlutterTypefaceProbeMethods(
                    xposed, packageName, flutterJniClass, replacementFontPath);
        } catch (ClassNotFoundException ignored) {
            bridgeProbe("DPIS_FONT Flutter typeface probe class not found: package="
                    + packageName + ", classLoader=" + appClassLoader);
        } catch (Throwable throwable) {
            DpisLog.e("DPIS_FONT Flutter typeface probe failed for " + packageName, throwable);
        }
    }

    static void callRetryWithClassLoader(ClassLoader classLoader, String source) {
        HookBackend xposed = storedXposed;
        DpisConfigStore store = storedStore;
        Arbitration.FontDomainPlan domainPlan = storedDomainPlan;
        String packageName = storedPackageName;
        if (xposed == null || store == null || domainPlan == null || packageName == null) {
            bridgeProbe("DPIS_FONT app-classloader-source: " + source
                    + " retry SKIPPED: stored refs null"
                    + ", xposed=" + (xposed != null)
                    + ", store=" + (store != null)
                    + ", domainPlan=" + (domainPlan != null)
                    + ", packageName=" + packageName);
            return;
        }
        bridgeProbe("DPIS_FONT app-classloader-source: " + source
                + " calling retryWithAppClassLoader"
                + ", classloader=" + classLoader
                + ", package=" + packageName);
        retryWithAppClassLoader(xposed, packageName, store, domainPlan, classLoader);
    }

    public static void install(HookBackend xposed,
                               String packageName,
                               DpisConfigStore store,
                               Arbitration.FontDomainPlan domainPlan) {
        DpisLog.i("DPIS_FONT Flutter settings install entry: package=" + packageName
                + ", hasXposed=" + (xposed != null)
                + ", hasStore=" + (store != null)
                + ", hasDomainPlan=" + (domainPlan != null)
                + ", flutterSettings="
                + (domainPlan != null && domainPlan.flutterSettingsEnabled));
        if (xposed == null) {
            DpisLog.i("DPIS_FONT Flutter settings install skipped: missing xposed for "
                    + packageName);
            return;
        }
        if (store == null) {
            DpisLog.i("DPIS_FONT Flutter settings install skipped: missing store for "
                    + packageName);
            return;
        }
        if (domainPlan == null || !domainPlan.flutterSettingsEnabled) {
            DpisLog.i("DPIS_FONT Flutter settings install skipped: disabled domain for "
                    + packageName);
            return;
        }
        FontScaleOverride.Result fontScale = FontScaleOverride.resolve(store, packageName, 1.0f);
        if (fontScale.targetPercent == null || fontScale.targetPercent <= 0
                || Math.abs(fontScale.effective - 1.0f) < EPSILON) {
            DpisLog.i("DPIS_FONT Flutter settings install skipped: inactive target for "
                    + packageName + ", targetPercent=" + fontScale.targetPercent
                    + ", effective=" + fontScale.effective);
            return;
        }
        DpisLog.i("DPIS_FONT Flutter settings install active: package=" + packageName
                + ", percent=" + fontScale.targetPercent
                + ", targetScale=" + fontScale.effective);
        bridgeProbe("DPIS_FONT Flutter semantic install active: package=" + packageName
                + ", percent=" + fontScale.targetPercent
                + ", targetScale=" + fontScale.effective);
        storedXposed = xposed;
        storedStore = store;
        storedDomainPlan = domainPlan;
        storedPackageName = packageName;
        installLoadedApkClassLoaderHook(xposed, packageName, fontScale.effective,
                fontScale.targetPercent);
        installContentProviderAttachClassLoaderHook(xposed, packageName, fontScale.effective,
                fontScale.targetPercent);
        installApplicationAttachClassLoaderHook(xposed, packageName, fontScale.effective,
                fontScale.targetPercent);
        installApplicationCreateClassLoaderHook(xposed, packageName, fontScale.effective,
                fontScale.targetPercent);
        installLoadedClassHook(xposed, packageName, fontScale.effective, fontScale.targetPercent);
        installBaseDexFindClassHook(xposed, packageName, fontScale.effective,
                fontScale.targetPercent);
        tryHookMessageBuilder(xposed, packageName, fontScale.effective, fontScale.targetPercent,
                Thread.currentThread().getContextClassLoader());
        tryHookMessageBuilder(xposed, packageName, fontScale.effective, fontScale.targetPercent,
                ClassLoader.getSystemClassLoader());
        tryHookSettingsChannel(packageName, fontScale.effective, fontScale.targetPercent,
                Thread.currentThread().getContextClassLoader());
        tryHookSettingsChannel(packageName, fontScale.effective, fontScale.targetPercent,
                ClassLoader.getSystemClassLoader());
        tryHookFlutterView(xposed, packageName, fontScale.effective, fontScale.targetPercent,
                Thread.currentThread().getContextClassLoader());
        tryHookFlutterView(xposed, packageName, fontScale.effective, fontScale.targetPercent,
                ClassLoader.getSystemClassLoader());
        tryHookFlutterFragment(xposed, packageName, fontScale.effective,
                fontScale.targetPercent, Thread.currentThread().getContextClassLoader());
        tryHookFlutterFragment(xposed, packageName, fontScale.effective,
                fontScale.targetPercent, ClassLoader.getSystemClassLoader());
        tryHookFlutterJni(xposed, packageName, fontScale.effective, fontScale.targetPercent,
                Thread.currentThread().getContextClassLoader());
        tryHookFlutterJni(xposed, packageName, fontScale.effective, fontScale.targetPercent,
                ClassLoader.getSystemClassLoader());
        installFlutterViewAttachBridge(xposed, packageName, fontScale.effective,
                fontScale.targetPercent);
    }

    public static DisplayMetrics cloneWithTargetScaledDensityForTest(DisplayMetrics metrics,
            float targetFontScale) {
        return cloneWithTargetScaledDensity(metrics, targetFontScale);
    }

    public static boolean isMessageBuilderClassForTest(String className) {
        return isMessageBuilderClass(className);
    }

    public static boolean isSettingsChannelClassForTest(String className) {
        return isSettingsChannelClass(className);
    }

    public static boolean isSettingsMessageBuilderClassForTest(String className) {
        return isMessageBuilderClass(className);
    }

    public static boolean isFlutterViewClassForTest(String className) {
        return isFlutterViewClass(className);
    }

    public static boolean isFlutterFragmentClassForTest(String className) {
        return isFlutterFragmentClass(className);
    }

    public static boolean isFlutterJniClassForTest(String className) {
        return isFlutterJniClass(className);
    }

    public static boolean isFlutterEngineTypeNameForTest(String className) {
        return isFlutterEngineTypeName(className);
    }

    public static boolean isSetTextScaleFactorMethodForTest(Method method) {
        return isSetTextScaleFactorMethod(method);
    }

    public static boolean isSetDisplayMetricsMethodForTest(Method method) {
        return isSetDisplayMetricsMethod(method);
    }

    public static boolean isPlatformMessageDispatchMethodForTest(Method method) {
        return isPlatformMessageDispatchMethod(method);
    }

    public static ByteBuffer replaceSettingsTextScaleFactorForTest(ByteBuffer buffer,
            int position,
            float targetFontScale) {
        return replaceSettingsTextScaleFactor(buffer, position, targetFontScale);
    }
}
