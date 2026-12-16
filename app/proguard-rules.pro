-adaptresourcefilenames
-keep class io.github.kwensiu.dpis.DpisApplication {
    static void markXposedSelfLoaded();
    boolean xposedSelfLoadedByLegacyConstructorHook;
}

# JNI receives the class object from Kotlin and looks up this method by name.
-keepclassmembers class io.github.kwensiu.dpis.diagnostics.DpisLog {
    public static void i(java.lang.String);
}

-keepclasseswithmembernames class * {
    native <methods>;
}

# AndroidX Window probes optional OEM extension and legacy sidecar APIs through reflection.
# Those APIs are supplied by the device, not bundled in the app, so their absence is expected.
-dontwarn androidx.window.extensions.**
-dontwarn androidx.window.sidecar.**
