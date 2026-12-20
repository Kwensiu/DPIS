package io.github.kwensiu.dpis.runtime.font;

import static io.github.kwensiu.dpis.runtime.font.FlutterHookDiagnostics.bridgeProbe;
import static io.github.kwensiu.dpis.runtime.font.FlutterSemanticHooks.resendFlutterUserSettings;
import static io.github.kwensiu.dpis.runtime.font.FlutterSemanticHooks.tryHookFlutterJni;
import static io.github.kwensiu.dpis.runtime.font.FlutterSemanticHooks.tryHookMessageBuilder;
import static io.github.kwensiu.dpis.runtime.font.FlutterSemanticHooks.tryHookSettingsChannel;
import static io.github.kwensiu.dpis.runtime.font.FlutterSettingsFontHookInstaller.callRetryWithClassLoader;
import static io.github.kwensiu.dpis.runtime.font.FlutterSettingsMessage.FLUTTER_JNI_CLASS;
import static io.github.kwensiu.dpis.runtime.font.FlutterSettingsMessage.FLUTTER_VIEW_CLASS;
import static io.github.kwensiu.dpis.runtime.font.FlutterSettingsMessage.MESSAGE_BUILDER_CLASS;
import static io.github.kwensiu.dpis.runtime.font.FlutterSettingsMessage.SETTINGS_CHANNEL_CLASS;
import static io.github.kwensiu.dpis.runtime.font.FlutterSettingsMessage.isFlutterEngineTypeName;
import static io.github.kwensiu.dpis.runtime.font.FlutterSettingsMessage.isFlutterViewClass;

import android.app.Activity;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;

import io.github.kwensiu.dpis.diagnostics.DpisLog;
import io.github.kwensiu.dpis.runtime.hooks.HookBackend;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

final class FlutterViewDiscovery {
    static void resetForHotReload() {
        FLUTTER_VIEW_ATTACH_BRIDGE_INSTALLED.set(false);
        ACTIVITY_RESUME_SCAN_INSTALLED.set(false);

        ACTIVE_ACTIVITY_SCAN_SCHEDULED.set(false);
    }

    private static final AtomicBoolean FLUTTER_VIEW_ATTACH_BRIDGE_INSTALLED = new AtomicBoolean();
    private static final AtomicBoolean ACTIVITY_RESUME_SCAN_INSTALLED = new AtomicBoolean();
    private static final AtomicBoolean ACTIVE_ACTIVITY_SCAN_SCHEDULED = new AtomicBoolean();

    static void probeClassLoaderCapability(ClassLoader classLoader, String packageName) {
        String[] targets = {
                FLUTTER_VIEW_CLASS,
                MESSAGE_BUILDER_CLASS,
                SETTINGS_CHANNEL_CLASS,
                FLUTTER_JNI_CLASS
        };
        for (String target : targets) {
            try {
                Class<?> found = Class.forName(target, false, classLoader);
                bridgeProbe("DPIS_FONT classloader-probe FOUND: " + target
                        + ", loader=" + found.getClassLoader()
                        + ", package=" + packageName);
            } catch (ClassNotFoundException e) {
                bridgeProbe("DPIS_FONT classloader-probe NOT_FOUND: " + target
                        + ", classLoader=" + classLoader
                        + ", package=" + packageName);
            } catch (Throwable t) {
                bridgeProbe("DPIS_FONT classloader-probe ERROR: " + target
                        + ", error=" + t.getClass().getName() + ": " + t.getMessage()
                        + ", package=" + packageName);
            }
        }
    }

    private static void tryExtractFlutterViewClassLoader(View root, String source) {
        if (root == null) {
            return;
        }
        try {
            View flutterView = findFlutterViewInTree(root);
            if (flutterView != null) {
                ClassLoader cl = flutterView.getClass().getClassLoader();
                bridgeProbe("DPIS_FONT app-classloader-source: visible-flutter-view"
                        + ", source=" + source
                        + ", viewClass=" + flutterView.getClass().getName()
                        + ", classloader=" + cl);
                callRetryWithClassLoader(cl, "visible-flutter-view-" + source);
            }
        } catch (Throwable t) {
            bridgeProbe("DPIS_FONT app-classloader-source: visible-flutter-view ERROR"
                    + ", source=" + source
                    + ", error=" + t.getClass().getName() + ": " + t.getMessage());
        }
    }

    private static View findFlutterViewInTree(View root) {
        if (root == null) {
            return null;
        }
        String className = root.getClass().getName();
        if (className.contains("Flutter") || className.contains("flutter")) {
            return root;
        }
        if (root instanceof android.view.ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) {
                View found = findFlutterViewInTree(group.getChildAt(i));
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    static void installFlutterViewAttachBridge(HookBackend xposed,
                                               String packageName,
                                               float targetFontScale,
                                               int targetPercent) {
        if (xposed == null || !FLUTTER_VIEW_ATTACH_BRIDGE_INSTALLED.compareAndSet(false, true)) {
            return;
        }
        try {
            Method method = View.class.getDeclaredMethod("onAttachedToWindow");
            xposed.hook(method)
                    .setExceptionMode(HookBackend.ExceptionMode.PROTECTIVE)
                    .intercept(chain -> {
                        Object result = chain.proceed();
                        Object view = chain.getThisObject();
                        if (view != null && isFlutterViewClass(view.getClass().getName())) {
                            installSemanticHooksFromFlutterObject(xposed, packageName,
                                    targetFontScale, targetPercent, view,
                                    "flutter-view-attached");
                            resendFlutterUserSettings(view, packageName, targetFontScale,
                                    targetPercent);
                        }
                        return result;
                    });
            DpisLog.i("DPIS_FONT Flutter view semantic attach bridge ready for " + packageName);
            bridgeProbe("DPIS_FONT Flutter semantic attach bridge ready for " + packageName);
        } catch (Throwable throwable) {
            FLUTTER_VIEW_ATTACH_BRIDGE_INSTALLED.set(false);
            DpisLog.e("DPIS_FONT Flutter view semantic attach bridge failed for "
                    + packageName, throwable);
        }
    }

    private static void installActivityResumeFlutterViewScan(HookBackend xposed,
                                                             String packageName,
                                                             float targetFontScale,
                                                             int targetPercent) {
        if (xposed == null || !ACTIVITY_RESUME_SCAN_INSTALLED.compareAndSet(false, true)) {
            return;
        }
        try {
            Method method = Activity.class.getDeclaredMethod("onResume");
            xposed.hook(method)
                    .setExceptionMode(HookBackend.ExceptionMode.PROTECTIVE)
                    .intercept(chain -> {
                        bridgeProbe("DPIS_HOOK_CALLBACK_PROBE fired: method=Activity.onResume"
                                + ", package=" + packageName
                                + ", thisObject=" + chain.getThisObject());
                        Object result = chain.proceed();
                        Object thisObject = chain.getThisObject();
                        if (thisObject instanceof Activity activity) {
                            View decorView = activity.getWindow() != null
                                    ? activity.getWindow().getDecorView()
                                    : null;
                            scanFlutterViews(decorView,
                                    xposed, packageName, targetFontScale, targetPercent,
                                    "activity-resume");
                            tryExtractFlutterViewClassLoader(decorView, "activity-resume");
                        }
                        return result;
                    });
            DpisLog.i("DPIS_FONT Flutter activity resume semantic scan ready for " + packageName);
            bridgeProbe("DPIS_FONT Flutter semantic activity scan ready for " + packageName);
        } catch (Throwable throwable) {
            ACTIVITY_RESUME_SCAN_INSTALLED.set(false);
            DpisLog.e("DPIS_FONT Flutter activity resume semantic scan failed for "
                    + packageName, throwable);
        }
    }


    private static void scheduleActiveActivityFlutterViewScans(HookBackend xposed,
                                                               String packageName,
                                                               float targetFontScale,
                                                               int targetPercent) {
        if (!ACTIVE_ACTIVITY_SCAN_SCHEDULED.compareAndSet(false, true)) {
            return;
        }
        try {
            Handler handler = new Handler(Looper.getMainLooper());
            long[] delays = {500L, 1500L, 3500L, 7000L, 12000L};
            for (long delay : delays) {
                handler.postDelayed(() -> {
                            bridgeProbe("DPIS_FONT Flutter semantic active activity scan runnable entered: package="
                                    + packageName + ", source=active-activity-" + delay + "ms");
                            scanActiveActivities(xposed, packageName,
                                    targetFontScale, targetPercent,
                                    "active-activity-" + delay + "ms");
                        },
                        delay);
            }
            bridgeProbe("DPIS_FONT Flutter semantic active activity scans scheduled: package="
                    + packageName);
        } catch (Throwable throwable) {
            ACTIVE_ACTIVITY_SCAN_SCHEDULED.set(false);
            bridgeProbe("DPIS_FONT Flutter semantic active activity scans schedule failed: package="
                    + packageName + ", error=" + throwable.getClass().getName()
                    + ": " + throwable.getMessage());
        }
    }


    // ActivityThread.mActivities is hidden; this guarded scan has no public API for attached activity instances.
    @SuppressWarnings("PrivateApi")
    private static void scanActiveActivities(HookBackend xposed,
                                             String packageName,
                                             float targetFontScale,
                                             int targetPercent,
                                             String source) {
        try {
            bridgeProbe("DPIS_FONT Flutter semantic active activity scan enter: package="
                    + packageName + ", source=" + source);
            Object activityThread = Class.forName("android.app.ActivityThread")
                    .getMethod("currentActivityThread")
                    .invoke(null);
            Object activitiesObject = readField(activityThread, "mActivities");
            if (!(activitiesObject instanceof Map<?, ?> activities)) {
                bridgeProbe("DPIS_FONT Flutter semantic active activity scan skipped: package="
                        + packageName + ", source=" + source
                        + ", activities=" + (activitiesObject == null
                        ? "null"
                        : activitiesObject.getClass().getName()));
                return;
            }
            int scanned = 0;
            for (Object record : activities.values()) {
                Object activityObject = readField(record, "activity");
                Object pausedObject = readField(record, "paused");
                if (!(activityObject instanceof Activity activity)) {
                    continue;
                }
                if (activity.isFinishing()) {
                    continue;
                }
                scanned++;
                scanFlutterViews(activity.getWindow() != null
                                ? activity.getWindow().getDecorView()
                                : null,
                        xposed, packageName, targetFontScale, targetPercent, source);
                bridgeProbe("DPIS_FONT Flutter semantic active activity scanned: package="
                        + packageName + ", source=" + source
                        + ", activity=" + activity.getClass().getName()
                        + ", paused=" + pausedObject
                        + ", scanned=" + scanned);
            }
            if (scanned == 0) {
                bridgeProbe("DPIS_FONT Flutter semantic active activity scan empty: package="
                        + packageName + ", source=" + source
                        + ", records=" + activities.size());
            }
        } catch (Throwable throwable) {
            bridgeProbe("DPIS_FONT Flutter semantic active activity scan failed: package="
                    + packageName + ", source=" + source
                    + ", error=" + throwable.getClass().getName()
                    + ": " + throwable.getMessage());
        }
    }

    static void scanFlutterViews(View view,
                                 HookBackend xposed,
                                 String packageName,
                                 float targetFontScale,
                                 int targetPercent,
                                 String source) {
        if (view == null) {
            return;
        }
        if (isFlutterViewClass(view.getClass().getName())) {
            bridgeProbe("DPIS_FONT Flutter semantic view found: package=" + packageName
                    + ", source=" + source
                    + ", view=" + view.getClass().getName()
                    + ", percent=" + targetPercent);
            installSemanticHooksFromFlutterObject(xposed, packageName, targetFontScale,
                    targetPercent, view, source);
            resendFlutterUserSettings(view, packageName, targetFontScale, targetPercent);
            return;
        }
        if (!(view instanceof ViewGroup group)) {
            return;
        }
        for (int i = 0; i < group.getChildCount(); i++) {
            scanFlutterViews(group.getChildAt(i), xposed, packageName, targetFontScale,
                    targetPercent, source);
        }
    }

    static void installSemanticHooksFromFlutterObject(HookBackend xposed,
                                                      String packageName,
                                                      float targetFontScale,
                                                      int targetPercent,
                                                      Object flutterObject,
                                                      String source) {
        if (flutterObject == null) {
            return;
        }
        ClassLoader classLoader = flutterObject.getClass().getClassLoader();
        installSemanticHooksFromClassLoader(xposed, packageName, targetFontScale,
                targetPercent, classLoader, source + "-classloader");
        Object engine = findFlutterEngine(flutterObject);
        if (engine == null || engine == flutterObject) {
            bridgeProbe("DPIS_FONT Flutter semantic engine not found: package=" + packageName
                    + ", source=" + source
                    + ", object=" + flutterObject.getClass().getName()
                    + ", percent=" + targetPercent);
            return;
        }
        installSemanticHooksFromClassLoader(xposed, packageName, targetFontScale,
                targetPercent, engine.getClass().getClassLoader(), source + "-engine");
        DpisLog.i("DPIS_FONT Flutter semantic hooks refreshed: source=" + source
                + ", object=" + flutterObject.getClass().getName()
                + ", engine=" + engine.getClass().getName()
                + ", package=" + packageName
                + ", percent=" + targetPercent);
        bridgeProbe("DPIS_FONT Flutter semantic hooks refreshed: source=" + source
                + ", object=" + flutterObject.getClass().getName()
                + ", engine=" + engine.getClass().getName()
                + ", package=" + packageName
                + ", percent=" + targetPercent);
    }

    static void installSemanticHooksFromClassLoader(HookBackend xposed,
                                                    String packageName,
                                                    float targetFontScale,
                                                    int targetPercent,
                                                    ClassLoader classLoader,
                                                    String source) {
        if (classLoader == null) {
            return;
        }
        tryHookMessageBuilder(xposed, packageName, targetFontScale, targetPercent, classLoader);
        tryHookSettingsChannel(packageName, targetFontScale, targetPercent, classLoader);
        tryHookFlutterJni(xposed, packageName, targetFontScale, targetPercent, classLoader);
        DpisLog.i("DPIS_FONT Flutter semantic classloader refresh: source=" + source
                + ", package=" + packageName + ", percent=" + targetPercent);
        bridgeProbe("DPIS_FONT Flutter semantic classloader refresh: source=" + source
                + ", package=" + packageName + ", percent=" + targetPercent);
    }

    private static Object findFlutterEngine(Object flutterObject) {
        Object fromMethod = findFlutterEngineFromMethods(flutterObject);
        if (fromMethod != null) {
            return fromMethod;
        }
        return findFlutterEngineFromFields(flutterObject);
    }

    private static Object findFlutterEngineFromMethods(Object flutterObject) {
        Class<?> clazz = flutterObject.getClass();
        while (clazz != null && clazz != Object.class) {
            for (Method method : clazz.getDeclaredMethods()) {
                if (method.getParameterTypes().length != 0
                        || !isFlutterEngineTypeName(method.getReturnType().getName())) {
                    continue;
                }
                try {
                    method.setAccessible(true);
                    return method.invoke(flutterObject);
                } catch (Throwable ignored) {
                }
            }
            clazz = clazz.getSuperclass();
        }
        return null;
    }

    private static Object findFlutterEngineFromFields(Object flutterObject) {
        Class<?> clazz = flutterObject.getClass();
        while (clazz != null && clazz != Object.class) {
            for (Field field : clazz.getDeclaredFields()) {
                if (!isFlutterEngineTypeName(field.getType().getName())) {
                    continue;
                }
                try {
                    field.setAccessible(true);
                    return field.get(flutterObject);
                } catch (Throwable ignored) {
                }
            }
            clazz = clazz.getSuperclass();
        }
        return null;
    }

    private static Object readField(Object target, String fieldName) {
        if (target == null || fieldName == null || fieldName.isEmpty()) {
            return null;
        }
        Class<?> clazz = target.getClass();
        while (clazz != null && clazz != Object.class) {
            try {
                Field field = clazz.getDeclaredField(fieldName);
                field.setAccessible(true);
                return field.get(target);
            } catch (ReflectiveOperationException ignored) {
                clazz = clazz.getSuperclass();
            }
        }
        return null;
    }
}
