package io.github.kwensiu.dpis.runtime.lifecycle;

import io.github.kwensiu.dpis.*;

import java.lang.reflect.Method;
import io.github.kwensiu.dpis.diagnostics.DpisLog;

public final class XposedSelfActivation {
    private static final String APPLICATION_CLASS_NAME = "io.github.kwensiu.dpis.DpisApplication";
    private static final String MARK_METHOD_NAME = "markXposedSelfLoaded";

    private XposedSelfActivation() {
    }

    public static boolean markIfSelfPackage(String packageName, ClassLoader classLoader, String source) {
        if (!BuildConfig.APPLICATION_ID.equals(packageName) || classLoader == null) {
            return false;
        }
        try {
            Class<?> applicationClass = classLoader.loadClass(APPLICATION_CLASS_NAME);
            Method mark = applicationClass.getDeclaredMethod(MARK_METHOD_NAME);
            mark.setAccessible(true);
            mark.invoke(null);
            DpisLog.i("xposed self activation marked: source=" + source
                    + ", appClass=" + applicationClass.getName());
            return true;
        } catch (Throwable throwable) {
            DpisLog.e("xposed self activation mark failed: source=" + source, throwable);
            return false;
        }
    }
}
