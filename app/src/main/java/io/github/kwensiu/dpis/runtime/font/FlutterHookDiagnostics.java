package io.github.kwensiu.dpis.runtime.font;

import io.github.kwensiu.dpis.BuildConfig;

final class FlutterHookDiagnostics {
    private static final String BRIDGE_LOG_PREFIX = "DPIS ";

    static void bridgeProbe(String message) {
        if (!BuildConfig.DEBUG) {
            return;
        }
        try {
            android.util.Log.i("DPIS", BRIDGE_LOG_PREFIX + message);
        } catch (Throwable ignored) {
            // Probe logging must never affect target app behavior.
        }
    }
}
