package com.dpis.module.runtime.font;

import static com.dpis.module.runtime.font.FlutterHookDiagnostics.bridgeProbe;
import static com.dpis.module.runtime.font.FlutterSemanticHooks.resendFlutterUserSettings;
import static com.dpis.module.runtime.font.FlutterSemanticHooks.tryHookFlutterJni;
import static com.dpis.module.runtime.font.FlutterSemanticHooks.tryHookMessageBuilder;
import static com.dpis.module.runtime.font.FlutterSemanticHooks.tryHookSettingsChannel;
import static com.dpis.module.runtime.font.FlutterSettingsFontHookInstaller.callRetryWithClassLoader;
import static com.dpis.module.runtime.font.FlutterSettingsMessage.FLUTTER_JNI_CLASS;
import static com.dpis.module.runtime.font.FlutterSettingsMessage.FLUTTER_VIEW_CLASS;
import static com.dpis.module.runtime.font.FlutterSettingsMessage.MESSAGE_BUILDER_CLASS;
import static com.dpis.module.runtime.font.FlutterSettingsMessage.SETTINGS_CHANNEL_CLASS;
import static com.dpis.module.runtime.font.FlutterSettingsMessage.isFlutterEngineTypeName;
import static com.dpis.module.runtime.font.FlutterSettingsMessage.isFlutterViewClass;

import android.app.Activity;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;

import com.dpis.module.diagnostics.DpisLog;
import com.dpis.module.runtime.hooks.HookBackend;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

final class FlutterViewDiscovery {
    static void resetForHotReload() {
        FLUTTER_VIEW_ATTACH_BRIDGE_INSTALLED.set(false);
        ACTIVITY_RESUME_SCAN_INSTALLED.set(false);
        VIEW_ROOT_SCAN_INSTALLED.set(false);
        ACTIVE_ACTIVITY_SCAN_SCHEDULED.set(false);
        ACTIVE_ACTIVITY_SCAN_THREAD_STARTED.set(false);
    }

    private static final AtomicBoolean FLUTTER_VIEW_ATTACH_BRIDGE_INSTALLED = new AtomicBoolean();
    private static final AtomicBoolean ACTIVITY_RESUME_SCAN_INSTALLED = new AtomicBoolean();
    private static final AtomicBoolean VIEW_ROOT_SCAN_INSTALLED = new AtomicBoolean();
    private static final AtomicBoolean ACTIVE_ACTIVITY_SCAN_SCHEDULED = new AtomicBoolean();
    private static final AtomicBoolean ACTIVE_ACTIVITY_SCAN_THREAD_STARTED = new AtomicBoolean();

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

    private static void installViewRootFlutterViewScan(HookBackend xposed,
                                                       String packageName,
                                                       float targetFontScale,
                                                       int targetPercent) {
        if (xposed == null || !VIEW_ROOT_SCAN_INSTALLED.compareAndSet(false, true)) {
            return;
        }
        try {
            Class<?> viewRootImplClass = Class.forName("android.view.ViewRootImpl", false,
                    ClassLoader.getSystemClassLoader());
            Method method = viewRootImplClass.getDeclaredMethod("performTraversals");
            final AtomicBoolean viewRootProbeLogged = new AtomicBoolean();
            xposed.hook(method)
                    .setExceptionMode(HookBackend.ExceptionMode.PROTECTIVE)
                    .intercept(chain -> {
                        if (viewRootProbeLogged.compareAndSet(false, true)) {
                            bridgeProbe("DPIS_HOOK_CALLBACK_PROBE fired: method=ViewRootImpl.performTraversals"
                                    + ", package=" + packageName);
                        }
                        Object result = chain.proceed();
                        Object root = readField(chain.getThisObject(), "mView");
                        if (root instanceof View view) {
                            scanFlutterViews(view, xposed, packageName, targetFontScale,
                                    targetPercent, "view-root");
                            tryExtractFlutterViewClassLoader(view, "view-root");
                        }
                        return result;
                    });
            DpisLog.i("DPIS_FONT Flutter view-root semantic scan ready for " + packageName);
            bridgeProbe("DPIS_FONT Flutter semantic view-root scan ready for " + packageName);
        } catch (Throwable throwable) {
            VIEW_ROOT_SCAN_INSTALLED.set(false);
            DpisLog.e("DPIS_FONT Flutter view-root semantic scan failed for "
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

    private static void startActiveActivityFlutterViewProbeThread(HookBackend xposed,
                                                                  String packageName,
                                                                  float targetFontScale,
                                                                  int targetPercent) {
        if (!ACTIVE_ACTIVITY_SCAN_THREAD_STARTED.compareAndSet(false, true)) {
            return;
        }
        try {
            Thread thread = new Thread(() -> {
                bridgeProbe("DPIS_FONT Flutter semantic active activity probe thread entered: package="
                        + packageName);
                long[] delays = {750L, 2000L, 4000L, 8000L, 14000L};
                for (long delay : delays) {
                    try {
                        Thread.sleep(delay);
                    } catch (InterruptedException interruptedException) {
                        Thread.currentThread().interrupt();
                        bridgeProbe("DPIS_FONT Flutter semantic active activity probe thread interrupted: package="
                                + packageName + ", error="
                                + interruptedException.getClass().getName());
                        return;
                    }
                    bridgeProbe("DPIS_FONT Flutter semantic active activity probe tick: package="
                            + packageName + ", delayMs=" + delay);
                    scanActiveActivities(xposed, packageName, targetFontScale, targetPercent,
                            "active-activity-thread-" + delay + "ms");
                }
            }, "dpis-flutter-active-activity-probe");
            thread.setDaemon(true);
            thread.start();
            bridgeProbe("DPIS_FONT Flutter semantic active activity probe thread scheduled: package="
                    + packageName);
        } catch (Throwable throwable) {
            ACTIVE_ACTIVITY_SCAN_THREAD_STARTED.set(false);
            bridgeProbe("DPIS_FONT Flutter semantic active activity probe thread failed: package="
                    + packageName + ", error=" + throwable.getClass().getName()
                    + ": " + throwable.getMessage());
        }
    }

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
