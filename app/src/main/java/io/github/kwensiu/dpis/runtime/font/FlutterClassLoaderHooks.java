package io.github.kwensiu.dpis.runtime.font;

import static io.github.kwensiu.dpis.runtime.font.FlutterHookDiagnostics.bridgeProbe;
import static io.github.kwensiu.dpis.runtime.font.FlutterSemanticHooks.hookFlutterJniClass;
import static io.github.kwensiu.dpis.runtime.font.FlutterSemanticHooks.hookFlutterSemanticClass;
import static io.github.kwensiu.dpis.runtime.font.FlutterSemanticHooks.hookFlutterViewClass;
import static io.github.kwensiu.dpis.runtime.font.FlutterSemanticHooks.hookMessageBuilderClass;
import static io.github.kwensiu.dpis.runtime.font.FlutterSemanticHooks.hookSettingsChannelClass;
import static io.github.kwensiu.dpis.runtime.font.FlutterSemanticHooks.tryHookFlutterFragment;
import static io.github.kwensiu.dpis.runtime.font.FlutterSemanticHooks.tryHookFlutterJni;
import static io.github.kwensiu.dpis.runtime.font.FlutterSemanticHooks.tryHookFlutterView;
import static io.github.kwensiu.dpis.runtime.font.FlutterSettingsFontHookInstaller.callRetryWithClassLoader;
import static io.github.kwensiu.dpis.runtime.font.FlutterSettingsMessage.isFlutterJniClass;
import static io.github.kwensiu.dpis.runtime.font.FlutterSettingsMessage.isFlutterSemanticClass;
import static io.github.kwensiu.dpis.runtime.font.FlutterSettingsMessage.isFlutterViewClass;
import static io.github.kwensiu.dpis.runtime.font.FlutterSettingsMessage.isMessageBuilderClass;
import static io.github.kwensiu.dpis.runtime.font.FlutterSettingsMessage.isSettingsChannelClass;
import static io.github.kwensiu.dpis.runtime.font.FlutterViewDiscovery.installSemanticHooksFromClassLoader;

import android.app.Application;
import android.content.ContentProvider;
import android.content.Context;
import android.content.pm.ProviderInfo;

import io.github.kwensiu.dpis.diagnostics.DpisLog;
import io.github.kwensiu.dpis.runtime.hooks.HookBackend;

import java.lang.reflect.Method;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

final class FlutterClassLoaderHooks {
    static void resetForHotReload() {
        CLASS_LOADER_HOOK_INSTALLED.set(false);
        BASE_DEX_FIND_CLASS_HOOK_INSTALLED.set(false);
        APPLICATION_ATTACH_HOOK_INSTALLED.set(false);
        APPLICATION_CREATE_HOOK_INSTALLED.set(false);
        CONTENT_PROVIDER_ATTACH_HOOK_INSTALLED.set(false);
        LOADED_APK_CLASS_LOADER_HOOK_INSTALLED.set(false);
    }

    private static final AtomicBoolean CLASS_LOADER_HOOK_INSTALLED = new AtomicBoolean();
    private static final AtomicBoolean BASE_DEX_FIND_CLASS_HOOK_INSTALLED = new AtomicBoolean();
    private static final AtomicBoolean APPLICATION_ATTACH_HOOK_INSTALLED = new AtomicBoolean();
    private static final AtomicBoolean APPLICATION_CREATE_HOOK_INSTALLED = new AtomicBoolean();
    private static final AtomicBoolean CONTENT_PROVIDER_ATTACH_HOOK_INSTALLED = new AtomicBoolean();
    private static final AtomicBoolean LOADED_APK_CLASS_LOADER_HOOK_INSTALLED = new AtomicBoolean();

    static void installLoadedClassHook(HookBackend xposed,
                                       String packageName,
                                       float targetFontScale,
                                       int targetPercent) {
        if (!CLASS_LOADER_HOOK_INSTALLED.compareAndSet(false, true)) {
            return;
        }
        try {
            Method method = ClassLoader.class.getDeclaredMethod(
                    "loadClass", String.class, boolean.class);
            xposed.hook(method)
                    .setExceptionMode(HookBackend.ExceptionMode.PROTECTIVE)
                    .intercept(chain -> {
                        Object result = chain.proceed();
                        if (result instanceof Class<?> loadedClass
                                && isMessageBuilderClass(loadedClass.getName())) {
                            hookMessageBuilderClass(xposed, packageName, targetFontScale,
                                    targetPercent, loadedClass);
                        } else if (result instanceof Class<?> loadedSettingsClass
                                && isSettingsChannelClass(loadedSettingsClass.getName())) {
                            hookSettingsChannelClass(packageName, targetFontScale,
                                    targetPercent, loadedSettingsClass);
                        } else if (result instanceof Class<?> loadedFlutterViewClass
                                && isFlutterViewClass(loadedFlutterViewClass.getName())) {
                            hookFlutterViewClass(xposed, packageName, targetFontScale,
                                    targetPercent, loadedFlutterViewClass);
                        } else if (result instanceof Class<?> loadedFlutterJniClass
                                && isFlutterJniClass(loadedFlutterJniClass.getName())) {
                            hookFlutterJniClass(xposed, packageName, targetFontScale,
                                    targetPercent, loadedFlutterJniClass);
                        }
                        return result;
                    });
            DpisLog.i("DPIS_FONT Flutter settings class-loader hook ready for " + packageName);
            bridgeProbe("DPIS_FONT Flutter semantic class-loader hook ready for " + packageName);
        } catch (Throwable throwable) {
            CLASS_LOADER_HOOK_INSTALLED.set(false);
            DpisLog.e("DPIS_FONT Flutter settings class-loader hook failed for "
                    + packageName, throwable);
        }
    }

    static void installBaseDexFindClassHook(HookBackend xposed,
                                            String packageName,
                                            float targetFontScale,
                                            int targetPercent) {
        if (xposed == null || !BASE_DEX_FIND_CLASS_HOOK_INSTALLED.compareAndSet(false, true)) {
            return;
        }
        try {
            Class<?> baseDexClassLoader = Class.forName("dalvik.system.BaseDexClassLoader",
                    false, ClassLoader.getSystemClassLoader());
            Method method = baseDexClassLoader.getDeclaredMethod("findClass", String.class);
            xposed.hook(method)
                    .setExceptionMode(HookBackend.ExceptionMode.PROTECTIVE)
                    .intercept(chain -> {
                        Object result = chain.proceed();
                        List<Object> args = chain.getArgs();
                        String requestedName = args != null && !args.isEmpty()
                                && args.get(0) instanceof String name ? name : null;
                        if (result instanceof Class<?> loadedClass
                                && isFlutterSemanticClass(loadedClass.getName())) {
                            bridgeProbe("DPIS_FONT Flutter semantic BaseDex findClass hit: package="
                                    + packageName + ", requested=" + requestedName
                                    + ", class=" + loadedClass.getName()
                                    + ", loader=" + loadedClass.getClassLoader());
                            hookFlutterSemanticClass(xposed, packageName, targetFontScale,
                                    targetPercent, loadedClass);
                        }
                        return result;
                    });
            DpisLog.i("DPIS_FONT Flutter BaseDex findClass hook ready for " + packageName);
            bridgeProbe("DPIS_FONT Flutter semantic BaseDex findClass hook ready for "
                    + packageName);
        } catch (Throwable throwable) {
            BASE_DEX_FIND_CLASS_HOOK_INSTALLED.set(false);
            DpisLog.e("DPIS_FONT Flutter BaseDex findClass hook failed for "
                    + packageName, throwable);
        }
    }

    // Application.attach is the guarded lifecycle hook point needed before Flutter class-loader setup.
    @SuppressWarnings("DiscouragedPrivateApi")
    static void installApplicationAttachClassLoaderHook(HookBackend xposed,
                                                        String packageName,
                                                        float targetFontScale,
                                                        int targetPercent) {
        if (xposed == null || !APPLICATION_ATTACH_HOOK_INSTALLED.compareAndSet(false, true)) {
            return;
        }
        try {
            Method method = Application.class.getDeclaredMethod("attach", Context.class);
            xposed.hook(method)
                    .setExceptionMode(HookBackend.ExceptionMode.PROTECTIVE)
                    .intercept(chain -> {
                        bridgeProbe("DPIS_FONT app-classloader-source: application-attach FIRED"
                                + ", package=" + packageName);
                        Object result = chain.proceed();
                        Object contextObject = chain.getArgs() != null && !chain.getArgs().isEmpty()
                                ? chain.getArgs().get(0)
                                : null;
                        if (contextObject instanceof Context context) {
                            ClassLoader classLoader = context.getClassLoader();
                            bridgeProbe("DPIS_FONT app-classloader-source: application-attach"
                                    + ", classloader=" + classLoader
                                    + ", package=" + packageName);
                            installSemanticHooksFromClassLoader(xposed, packageName,
                                    targetFontScale, targetPercent, classLoader,
                                    "application-attach");
                            tryHookFlutterView(xposed, packageName, targetFontScale,
                                    targetPercent, classLoader);
                            tryHookFlutterFragment(xposed, packageName, targetFontScale,
                                    targetPercent, classLoader);
                            callRetryWithClassLoader(classLoader, "application-attach");
                        } else {
                            bridgeProbe("DPIS_FONT app-classloader-source: application-attach"
                                    + " context NOT instanceof Context"
                                    + ", contextObject=" + contextObject
                                    + ", args=" + chain.getArgs());
                        }
                        return result;
                    });
            DpisLog.i("DPIS_FONT Flutter application classloader hook ready for " + packageName);
            bridgeProbe("DPIS_FONT Flutter semantic application classloader hook ready for "
                    + packageName);
        } catch (Throwable throwable) {
            APPLICATION_ATTACH_HOOK_INSTALLED.set(false);
            DpisLog.e("DPIS_FONT Flutter application classloader hook failed for "
                    + packageName, throwable);
        }
    }

    static void installApplicationCreateClassLoaderHook(HookBackend xposed,
                                                        String packageName,
                                                        float targetFontScale,
                                                        int targetPercent) {
        if (xposed == null || !APPLICATION_CREATE_HOOK_INSTALLED.compareAndSet(false, true)) {
            return;
        }
        try {
            Method method = Application.class.getDeclaredMethod("onCreate");
            xposed.hook(method)
                    .setExceptionMode(HookBackend.ExceptionMode.PROTECTIVE)
                    .intercept(chain -> {
                        bridgeProbe("DPIS_FONT app-classloader-source: application-onCreate FIRED"
                                + ", package=" + packageName);
                        Object result = chain.proceed();
                        Object thisObject = chain.getThisObject();
                        if (thisObject instanceof Application application) {
                            Context context = application.getApplicationContext();
                            ClassLoader classLoader = context != null
                                    ? context.getClassLoader()
                                    : application.getClassLoader();
                            bridgeProbe("DPIS_FONT app-classloader-source: application-onCreate"
                                    + ", classloader=" + classLoader
                                    + ", package=" + packageName);
                            installSemanticHooksFromClassLoader(xposed, packageName,
                                    targetFontScale, targetPercent, classLoader,
                                    "application-onCreate");
                            tryHookFlutterView(xposed, packageName, targetFontScale,
                                    targetPercent, classLoader);
                            tryHookFlutterFragment(xposed, packageName, targetFontScale,
                                    targetPercent, classLoader);
                            tryHookFlutterJni(xposed, packageName, targetFontScale,
                                    targetPercent, classLoader);
                            callRetryWithClassLoader(classLoader, "application-onCreate");
                        } else {
                            bridgeProbe("DPIS_FONT app-classloader-source: application-onCreate"
                                    + " thisObject NOT Application"
                                    + ", thisObject=" + thisObject);
                        }
                        return result;
                    });
            DpisLog.i("DPIS_FONT Flutter application onCreate classloader hook ready for "
                    + packageName);
            bridgeProbe("DPIS_FONT Flutter semantic application onCreate classloader hook ready for "
                    + packageName);
        } catch (Throwable throwable) {
            APPLICATION_CREATE_HOOK_INSTALLED.set(false);
            DpisLog.e("DPIS_FONT Flutter application onCreate classloader hook failed for "
                    + packageName, throwable);
        }
    }

    static void installContentProviderAttachClassLoaderHook(HookBackend xposed,
                                                            String packageName,
                                                            float targetFontScale,
                                                            int targetPercent) {
        if (xposed == null
                || !CONTENT_PROVIDER_ATTACH_HOOK_INSTALLED.compareAndSet(false, true)) {
            return;
        }
        try {
            Method method = ContentProvider.class.getDeclaredMethod("attachInfo",
                    Context.class, ProviderInfo.class);
            xposed.hook(method)
                    .setExceptionMode(HookBackend.ExceptionMode.PROTECTIVE)
                    .intercept(chain -> {
                        bridgeProbe("DPIS_FONT app-classloader-source: content-provider-attach FIRED"
                                + ", package=" + packageName);
                        Object result = chain.proceed();
                        Object contextObject = chain.getArgs() != null && !chain.getArgs().isEmpty()
                                ? chain.getArgs().get(0)
                                : null;
                        if (contextObject instanceof Context context) {
                            ClassLoader classLoader = context.getClassLoader();
                            bridgeProbe("DPIS_FONT app-classloader-source: content-provider-attach"
                                    + ", classloader=" + classLoader
                                    + ", package=" + packageName);
                            installSemanticHooksFromClassLoader(xposed, packageName,
                                    targetFontScale, targetPercent, classLoader,
                                    "content-provider-attach");
                            tryHookFlutterView(xposed, packageName, targetFontScale,
                                    targetPercent, classLoader);
                            tryHookFlutterFragment(xposed, packageName, targetFontScale,
                                    targetPercent, classLoader);
                            tryHookFlutterJni(xposed, packageName, targetFontScale,
                                    targetPercent, classLoader);
                            callRetryWithClassLoader(classLoader, "content-provider-attach");
                        } else {
                            bridgeProbe("DPIS_FONT app-classloader-source: content-provider-attach"
                                    + " context NOT instanceof Context"
                                    + ", contextObject=" + contextObject
                                    + ", args=" + chain.getArgs());
                        }
                        return result;
                    });
            DpisLog.i("DPIS_FONT Flutter content provider classloader hook ready for "
                    + packageName);
            bridgeProbe("DPIS_FONT Flutter semantic content provider classloader hook ready for "
                    + packageName);
        } catch (Throwable throwable) {
            CONTENT_PROVIDER_ATTACH_HOOK_INSTALLED.set(false);
            DpisLog.e("DPIS_FONT Flutter content provider classloader hook failed for "
                    + packageName, throwable);
        }
    }

    // LoadedApk.getClassLoader has no public equivalent for intercepting Flutter's loader creation.
    @SuppressWarnings({"PrivateApi", "DiscouragedPrivateApi"})
    static void installLoadedApkClassLoaderHook(HookBackend xposed,
                                                String packageName,
                                                float targetFontScale,
                                                int targetPercent) {
        if (xposed == null || !LOADED_APK_CLASS_LOADER_HOOK_INSTALLED.compareAndSet(false, true)) {
            return;
        }
        try {
            Class<?> loadedApkClass = Class.forName("android.app.LoadedApk", false,
                    ClassLoader.getSystemClassLoader());
            Method method = loadedApkClass.getDeclaredMethod("getClassLoader");
            xposed.hook(method)
                    .setExceptionMode(HookBackend.ExceptionMode.PROTECTIVE)
                    .intercept(chain -> {
                        bridgeProbe("DPIS_FONT app-classloader-source: loaded-apk-getClassLoader FIRED"
                                + ", package=" + packageName);
                        Object result = chain.proceed();
                        if (result instanceof ClassLoader classLoader) {
                            bridgeProbe("DPIS_FONT app-classloader-source: loaded-apk-getClassLoader"
                                    + ", classloader=" + classLoader
                                    + ", package=" + packageName);
                            installSemanticHooksFromClassLoader(xposed, packageName,
                                    targetFontScale, targetPercent, classLoader,
                                    "loaded-apk-getClassLoader");
                            tryHookFlutterView(xposed, packageName, targetFontScale,
                                    targetPercent, classLoader);
                            tryHookFlutterFragment(xposed, packageName, targetFontScale,
                                    targetPercent, classLoader);
                            tryHookFlutterJni(xposed, packageName, targetFontScale,
                                    targetPercent, classLoader);
                            callRetryWithClassLoader(classLoader, "loaded-apk-getClassLoader");
                        } else {
                            bridgeProbe("DPIS_FONT app-classloader-source: loaded-apk-getClassLoader"
                                    + " result NOT ClassLoader"
                                    + ", result=" + result
                                    + ", package=" + packageName);
                        }
                        return result;
                    });
            DpisLog.i("DPIS_FONT Flutter loadedApk classloader hook ready for " + packageName);
            bridgeProbe("DPIS_FONT Flutter semantic loadedApk classloader hook ready for "
                    + packageName);
        } catch (Throwable throwable) {
            LOADED_APK_CLASS_LOADER_HOOK_INSTALLED.set(false);
            DpisLog.e("DPIS_FONT Flutter loadedApk classloader hook failed for "
                    + packageName, throwable);
        }
    }
}
