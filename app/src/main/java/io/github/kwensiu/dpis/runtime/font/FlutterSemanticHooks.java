package io.github.kwensiu.dpis.runtime.font;

import static io.github.kwensiu.dpis.runtime.font.FlutterHookDiagnostics.bridgeProbe;
import static io.github.kwensiu.dpis.runtime.font.FlutterSettingsFontHookInstaller.EPSILON;
import static io.github.kwensiu.dpis.runtime.font.FlutterSettingsMessage.FLUTTER_FRAGMENT_CLASS;
import static io.github.kwensiu.dpis.runtime.font.FlutterSettingsMessage.FLUTTER_JNI_CLASS;
import static io.github.kwensiu.dpis.runtime.font.FlutterSettingsMessage.FLUTTER_VIEW_CLASS;
import static io.github.kwensiu.dpis.runtime.font.FlutterSettingsMessage.MESSAGE_BUILDER_CLASS;
import static io.github.kwensiu.dpis.runtime.font.FlutterSettingsMessage.PlatformMessageIndexes;
import static io.github.kwensiu.dpis.runtime.font.FlutterSettingsMessage.SETTINGS_CHANNEL_CLASS;
import static io.github.kwensiu.dpis.runtime.font.FlutterSettingsMessage.SETTINGS_CHANNEL_NAME;
import static io.github.kwensiu.dpis.runtime.font.FlutterSettingsMessage.cloneWithTargetScaledDensity;
import static io.github.kwensiu.dpis.runtime.font.FlutterSettingsMessage.findPlatformMessageIndexes;
import static io.github.kwensiu.dpis.runtime.font.FlutterSettingsMessage.isFlutterFragmentClass;
import static io.github.kwensiu.dpis.runtime.font.FlutterSettingsMessage.isFlutterJniClass;
import static io.github.kwensiu.dpis.runtime.font.FlutterSettingsMessage.isFlutterViewClass;
import static io.github.kwensiu.dpis.runtime.font.FlutterSettingsMessage.isMessageBuilderClass;
import static io.github.kwensiu.dpis.runtime.font.FlutterSettingsMessage.isPlatformMessageDispatchMethod;
import static io.github.kwensiu.dpis.runtime.font.FlutterSettingsMessage.isSetDisplayMetricsMethod;
import static io.github.kwensiu.dpis.runtime.font.FlutterSettingsMessage.isSetTextScaleFactorMethod;
import static io.github.kwensiu.dpis.runtime.font.FlutterSettingsMessage.isSettingsChannelClass;
import static io.github.kwensiu.dpis.runtime.font.FlutterSettingsMessage.replaceSettingsTextScaleFactor;
import static io.github.kwensiu.dpis.runtime.font.FlutterViewDiscovery.installSemanticHooksFromFlutterObject;
import static io.github.kwensiu.dpis.runtime.font.FlutterViewDiscovery.scanFlutterViews;

import android.util.DisplayMetrics;
import android.view.View;

import io.github.kwensiu.dpis.diagnostics.DpisLog;
import io.github.kwensiu.dpis.runtime.hooks.HookBackend;

import java.lang.reflect.Method;
import java.nio.ByteBuffer;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

final class FlutterSemanticHooks {
    static void resetForHotReload() {
        HOOKED_CLASSES.clear();
        RESENT_SETTINGS_VIEW_IDS.clear();
    }

    static final Set<String> HOOKED_CLASSES = Collections.newSetFromMap(new ConcurrentHashMap<>());
    private static final Set<Integer> RESENT_SETTINGS_VIEW_IDS = Collections.newSetFromMap(new ConcurrentHashMap<>());

    static void tryHookMessageBuilder(HookBackend xposed,
                                      String packageName,
                                      float targetFontScale,
                                      int targetPercent,
                                      ClassLoader classLoader) {
        if (classLoader == null) {
            return;
        }
        try {
            Class<?> clazz = Class.forName(MESSAGE_BUILDER_CLASS, false, classLoader);
            hookMessageBuilderClass(xposed, packageName, targetFontScale, targetPercent, clazz);
        } catch (ClassNotFoundException ignored) {
        } catch (Throwable throwable) {
            DpisLog.e("DPIS_FONT Flutter settings immediate hook failed for "
                    + packageName, throwable);
        }
    }

    static void tryHookFlutterView(HookBackend xposed,
                                   String packageName,
                                   float targetFontScale,
                                   int targetPercent,
                                   ClassLoader classLoader) {
        if (classLoader == null) {
            return;
        }
        try {
            Class<?> clazz = Class.forName(FLUTTER_VIEW_CLASS, false, classLoader);
            hookFlutterViewClass(xposed, packageName, targetFontScale, targetPercent, clazz);
        } catch (ClassNotFoundException ignored) {
        } catch (Throwable throwable) {
            DpisLog.e("DPIS_FONT Flutter view immediate hook failed for "
                    + packageName, throwable);
        }
    }

    static void tryHookFlutterFragment(HookBackend xposed,
                                       String packageName,
                                       float targetFontScale,
                                       int targetPercent,
                                       ClassLoader classLoader) {
        if (classLoader == null) {
            return;
        }
        try {
            Class<?> clazz = Class.forName(FLUTTER_FRAGMENT_CLASS, false, classLoader);
            hookFlutterFragmentClass(xposed, packageName, targetFontScale, targetPercent, clazz);
        } catch (ClassNotFoundException ignored) {
        } catch (Throwable throwable) {
            DpisLog.e("DPIS_FONT Flutter fragment immediate hook failed for "
                    + packageName, throwable);
        }
    }

    static void tryHookSettingsChannel(String packageName,
                                       float targetFontScale,
                                       int targetPercent,
                                       ClassLoader classLoader) {
        if (classLoader == null) {
            return;
        }
        try {
            Class<?> clazz = Class.forName(SETTINGS_CHANNEL_CLASS, false, classLoader);
            hookSettingsChannelClass(packageName, targetFontScale, targetPercent, clazz);
        } catch (ClassNotFoundException ignored) {
        } catch (Throwable throwable) {
            DpisLog.e("DPIS_FONT Flutter SettingsChannel immediate observe failed for "
                    + packageName, throwable);
        }
    }

    static void tryHookFlutterJni(HookBackend xposed,
                                  String packageName,
                                  float targetFontScale,
                                  int targetPercent,
                                  ClassLoader classLoader) {
        if (classLoader == null) {
            return;
        }
        try {
            Class<?> clazz = Class.forName(FLUTTER_JNI_CLASS, false, classLoader);
            hookFlutterJniClass(xposed, packageName, targetFontScale, targetPercent, clazz);
        } catch (ClassNotFoundException ignored) {
        } catch (Throwable throwable) {
            DpisLog.e("DPIS_FONT FlutterJNI immediate hook failed for "
                    + packageName, throwable);
        }
    }

    static void hookFlutterSemanticClass(HookBackend xposed,
                                         String packageName,
                                         float targetFontScale,
                                         int targetPercent,
                                         Class<?> clazz) {
        if (clazz == null) {
            return;
        }
        if (isMessageBuilderClass(clazz.getName())) {
            hookMessageBuilderClass(xposed, packageName, targetFontScale, targetPercent, clazz);
        } else if (isSettingsChannelClass(clazz.getName())) {
            hookSettingsChannelClass(packageName, targetFontScale, targetPercent, clazz);
        } else if (isFlutterViewClass(clazz.getName())) {
            hookFlutterViewClass(xposed, packageName, targetFontScale, targetPercent, clazz);
        } else if (isFlutterFragmentClass(clazz.getName())) {
            hookFlutterFragmentClass(xposed, packageName, targetFontScale, targetPercent, clazz);
        } else if (isFlutterJniClass(clazz.getName())) {
            hookFlutterJniClass(xposed, packageName, targetFontScale, targetPercent, clazz);
        }
    }

    static void hookMessageBuilderClass(HookBackend xposed,
                                        String packageName,
                                        float targetFontScale,
                                        int targetPercent,
                                        Class<?> clazz) {
        if (xposed == null || clazz == null || !isMessageBuilderClass(clazz.getName())) {
            return;
        }
        String key = clazz.getName() + "@"
                + System.identityHashCode(clazz.getClassLoader()) + "@"
                + System.identityHashCode(clazz);
        if (!HOOKED_CLASSES.add(key)) {
            return;
        }
        boolean hookedAny = false;
        for (Method method : clazz.getDeclaredMethods()) {
            if (isSetTextScaleFactorMethod(method)) {
                hookSetTextScaleFactor(xposed, packageName, targetFontScale, targetPercent, method);
                hookedAny = true;
            } else if (isSetDisplayMetricsMethod(method)) {
                hookSetDisplayMetrics(xposed, packageName, targetFontScale, targetPercent, method);
                hookedAny = true;
            }
        }
        if (hookedAny) {
            DpisLog.i("DPIS_FONT Flutter settings hook ready: class="
                    + clazz.getName() + ", percent=" + targetPercent);
        } else {
            DpisLog.i("DPIS_FONT Flutter settings hook skipped: no supported methods in "
                    + clazz.getName());
        }
    }

    static void hookFlutterViewClass(HookBackend xposed,
                                     String packageName,
                                     float targetFontScale,
                                     int targetPercent,
                                     Class<?> clazz) {
        if (xposed == null || clazz == null || !isFlutterViewClass(clazz.getName())) {
            return;
        }
        String key = clazz.getName() + "@"
                + System.identityHashCode(clazz.getClassLoader()) + "@"
                + System.identityHashCode(clazz);
        if (!HOOKED_CLASSES.add(key)) {
            return;
        }
        try {
            Method attachMethod = clazz.getDeclaredMethod("attachToFlutterEngine",
                    Class.forName("io.flutter.embedding.engine.FlutterEngine",
                            false, clazz.getClassLoader()));
            xposed.hook(attachMethod)
                    .setExceptionMode(HookBackend.ExceptionMode.PROTECTIVE)
                    .intercept(chain -> {
                        Object result = chain.proceed();
                        List<Object> args = chain.getArgs();
                        if (args != null && !args.isEmpty()) {
                            installSemanticHooksFromFlutterObject(xposed, packageName,
                                    targetFontScale, targetPercent, args.get(0),
                                    "flutter-view-engine-arg");
                        }
                        installSemanticHooksFromFlutterObject(xposed, packageName,
                                targetFontScale, targetPercent, chain.getThisObject(),
                                "flutter-view-attach-method");
                        resendFlutterUserSettings(chain.getThisObject(), packageName,
                                targetFontScale, targetPercent);
                        return result;
                    });
            DpisLog.i("DPIS_FONT Flutter view attach hook ready for " + packageName);
            bridgeProbe("DPIS_FONT Flutter semantic view attach hook ready for " + packageName);
        } catch (Throwable throwable) {
            DpisLog.e("DPIS_FONT Flutter view attach hook failed for " + packageName,
                    throwable);
        }
    }

    private static void hookFlutterFragmentClass(HookBackend xposed,
                                                 String packageName,
                                                 float targetFontScale,
                                                 int targetPercent,
                                                 Class<?> clazz) {
        if (xposed == null || clazz == null || !isFlutterFragmentClass(clazz.getName())) {
            return;
        }
        String key = clazz.getName() + "@"
                + System.identityHashCode(clazz.getClassLoader()) + "@"
                + System.identityHashCode(clazz);
        if (!HOOKED_CLASSES.add(key)) {
            return;
        }
        try {
            Method method = clazz.getDeclaredMethod("onViewCreated", View.class,
                    Class.forName("android.os.Bundle", false, clazz.getClassLoader()));
            xposed.hook(method)
                    .setExceptionMode(HookBackend.ExceptionMode.PROTECTIVE)
                    .intercept(chain -> {
                        Object result = chain.proceed();
                        Object viewObject = chain.getArgs() != null && !chain.getArgs().isEmpty()
                                ? chain.getArgs().get(0)
                                : null;
                        if (viewObject instanceof View view) {
                            bridgeProbe("DPIS_FONT Flutter semantic fragment view created: package="
                                    + packageName + ", source=flutter-fragment-onViewCreated"
                                    + ", view=" + view.getClass().getName());
                            scanFlutterViews(view, xposed, packageName, targetFontScale,
                                    targetPercent, "flutter-fragment-onViewCreated");
                        }
                        return result;
                    });
            DpisLog.i("DPIS_FONT Flutter fragment semantic hook ready for " + packageName);
            bridgeProbe("DPIS_FONT Flutter semantic fragment view hook ready for " + packageName);
        } catch (Throwable throwable) {
            DpisLog.e("DPIS_FONT Flutter fragment semantic hook failed for "
                    + packageName, throwable);
        }
    }

    static void hookFlutterJniClass(HookBackend xposed,
                                    String packageName,
                                    float targetFontScale,
                                    int targetPercent,
                                    Class<?> clazz) {
        if (xposed == null || clazz == null || !isFlutterJniClass(clazz.getName())) {
            return;
        }
        String key = clazz.getName() + "@"
                + System.identityHashCode(clazz.getClassLoader()) + "@"
                + System.identityHashCode(clazz);
        if (!HOOKED_CLASSES.add(key)) {
            return;
        }
        boolean hookedAny = false;
        for (Method method : clazz.getDeclaredMethods()) {
            if (!isPlatformMessageDispatchMethod(method)) {
                continue;
            }
            hookPlatformMessageDispatch(xposed, packageName, targetFontScale,
                    targetPercent, method);
            hookedAny = true;
        }
        if (hookedAny) {
            DpisLog.i("DPIS_FONT FlutterJNI platform message hook ready: class="
                    + clazz.getName() + ", percent=" + targetPercent);
        } else {
            DpisLog.i("DPIS_FONT FlutterJNI hook skipped: no platform message methods in "
                    + clazz.getName());
        }
    }

    static void hookSettingsChannelClass(String packageName,
                                         float targetFontScale,
                                         int targetPercent,
                                         Class<?> clazz) {
        if (clazz == null || !isSettingsChannelClass(clazz.getName())) {
            return;
        }
        String key = clazz.getName() + "@"
                + System.identityHashCode(clazz.getClassLoader()) + "@"
                + System.identityHashCode(clazz);
        if (!HOOKED_CLASSES.add(key)) {
            return;
        }
        DpisLog.i("DPIS_FONT Flutter class observed: class=" + clazz.getName()
                + ", package=" + packageName
                + ", percent=" + targetPercent
                + ", targetScale=" + targetFontScale);
        for (Method method : clazz.getDeclaredMethods()) {
            DpisLog.i("DPIS_FONT Flutter SettingsChannel method observed: "
                    + method.toGenericString() + ", package=" + packageName
                    + ", percent=" + targetPercent + ", targetScale=" + targetFontScale);
        }
    }

    static void resendFlutterUserSettings(Object thisObject,
                                          String packageName,
                                          float targetFontScale,
                                          int targetPercent) {
        if (thisObject == null) {
            return;
        }
        int viewId = System.identityHashCode(thisObject);
        if (!RESENT_SETTINGS_VIEW_IDS.add(viewId)) {
            return;
        }
        try {
            Method method = thisObject.getClass().getDeclaredMethod("sendUserSettingsToFlutter");
            method.setAccessible(true);
            method.invoke(thisObject);
            DpisLog.i("DPIS_FONT Flutter view resend user settings: package="
                    + packageName + ", percent=" + targetPercent
                    + ", targetScale=" + targetFontScale);
            bridgeProbe("DPIS_FONT Flutter semantic resend user settings: package="
                    + packageName + ", percent=" + targetPercent
                    + ", targetScale=" + targetFontScale);
        } catch (Throwable throwable) {
            DpisLog.e("DPIS_FONT Flutter view resend user settings failed for "
                    + packageName, throwable);
            bridgeProbe("DPIS_FONT Flutter semantic resend failed: package=" + packageName
                    + ", object=" + thisObject.getClass().getName()
                    + ", error=" + throwable.getClass().getName()
                    + ": " + throwable.getMessage());
        }
    }

    private static void hookPlatformMessageDispatch(HookBackend xposed,
                                                    String packageName,
                                                    float targetFontScale,
                                                    int targetPercent,
                                                    Method method) {
        try {
            xposed.hook(method)
                    .setExceptionMode(HookBackend.ExceptionMode.PROTECTIVE)
                    .intercept(chain -> {
                        List<Object> args = chain.getArgs();
                        PlatformMessageIndexes indexes = findPlatformMessageIndexes(args);
                        if (indexes == null) {
                            return chain.proceed();
                        }
                        if (!SETTINGS_CHANNEL_NAME.equals(args.get(indexes.channelIndex()))) {
                            return chain.proceed();
                        }
                        Object bufferObject = args.get(indexes.bufferIndex());
                        Object positionObject = args.get(indexes.positionIndex());
                        if (!(bufferObject instanceof ByteBuffer buffer)
                                || !(positionObject instanceof Integer position)) {
                            return chain.proceed();
                        }
                        ByteBuffer adjusted = replaceSettingsTextScaleFactor(
                                buffer, position, targetFontScale);
                        if (adjusted == null) {
                            return chain.proceed();
                        }
                        Object[] adjustedArgs = args.toArray();
                        adjustedArgs[indexes.bufferIndex()] = adjusted;
                        adjustedArgs[indexes.positionIndex()] = adjusted.remaining();
                        Object result = chain.proceed(adjustedArgs);
                        DpisLog.i("DPIS_FONT FlutterJNI settings message override: percent="
                                + targetPercent + ", targetScale=" + targetFontScale
                                + ", package=" + packageName
                                + ", method=" + method.getName());
                        bridgeProbe("DPIS_FONT Flutter semantic settings override: package="
                                + packageName
                                + ", percent=" + targetPercent
                                + ", targetScale=" + targetFontScale
                                + ", method=" + method.getName());
                        return result;
                    });
        } catch (Throwable throwable) {
            DpisLog.e("DPIS_FONT FlutterJNI platform message hook failed for "
                    + packageName + ": " + method.toGenericString(), throwable);
        }
    }

    private static void hookSetTextScaleFactor(HookBackend xposed,
                                               String packageName,
                                               float targetFontScale,
                                               int targetPercent,
                                               Method method) {
        try {
            xposed.hook(method)
                    .setExceptionMode(HookBackend.ExceptionMode.PROTECTIVE)
                    .intercept(chain -> {
                        float incoming = (Float) chain.getArg(0);
                        if (Math.abs(incoming - targetFontScale) < EPSILON) {
                            return chain.proceed();
                        }
                        Object result = chain.proceed(new Object[]{targetFontScale});
                        DpisLog.i("DPIS_FONT Flutter settings textScaleFactor override: in="
                                + incoming + ", out=" + targetFontScale
                                + ", percent=" + targetPercent
                                + ", package=" + packageName);
                        return result;
                    });
        } catch (Throwable throwable) {
            DpisLog.e("DPIS_FONT Flutter settings setTextScaleFactor hook failed for "
                    + packageName, throwable);
        }
    }

    private static void hookSetDisplayMetrics(HookBackend xposed,
                                              String packageName,
                                              float targetFontScale,
                                              int targetPercent,
                                              Method method) {
        try {
            xposed.hook(method)
                    .setExceptionMode(HookBackend.ExceptionMode.PROTECTIVE)
                    .intercept(chain -> {
                        Object metricsObject = chain.getArg(0);
                        if (!(metricsObject instanceof DisplayMetrics metrics)) {
                            return chain.proceed();
                        }
                        DisplayMetrics adjusted = cloneWithTargetScaledDensity(
                                metrics, targetFontScale);
                        if (Math.abs(adjusted.scaledDensity - metrics.scaledDensity) < EPSILON) {
                            return chain.proceed();
                        }
                        Object result = chain.proceed(new Object[]{adjusted});
                        DpisLog.i("DPIS_FONT Flutter settings DisplayMetrics override: scaledDensity="
                                + metrics.scaledDensity + " -> " + adjusted.scaledDensity
                                + ", density=" + adjusted.density
                                + ", percent=" + targetPercent
                                + ", package=" + packageName);
                        return result;
                    });
        } catch (Throwable throwable) {
            DpisLog.e("DPIS_FONT Flutter settings setDisplayMetrics hook failed for "
                    + packageName, throwable);
        }
    }
}
