package io.github.kwensiu.dpis.runtime.font;

import static io.github.kwensiu.dpis.runtime.font.FlutterHookDiagnostics.bridgeProbe;
import static io.github.kwensiu.dpis.runtime.font.FlutterSemanticHooks.HOOKED_CLASSES;
import static io.github.kwensiu.dpis.runtime.font.FlutterSettingsMessage.isFlutterJniClass;

import android.content.res.AssetManager;
import android.os.Process;

import io.github.kwensiu.dpis.diagnostics.DpisLog;
import io.github.kwensiu.dpis.runtime.hooks.HookBackend;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

final class FlutterTypefaceOverlay {
    static void resetForHotReload() {
        synchronized (TYPEFACE_OVERLAY_LOCK) {
            TYPEFACE_OVERLAY_PATHS.clear();
        }
    }

    private static final Map<AssetManager, String> TYPEFACE_OVERLAY_PATHS =
            Collections.synchronizedMap(new WeakHashMap<>());
    private static final Object TYPEFACE_OVERLAY_LOCK = new Object();
    private static final String TYPEFACE_OVERLAY_PREFIX = "dpis_flutter_typeface_";
    private static final long STALE_TYPEFACE_OVERLAY_AGE_MS = 24L * 60L * 60L * 1000L;

    static void hookFlutterTypefaceProbeMethods(
            HookBackend xposed,
            String packageName,
            Class<?> clazz,
            String replacementFontPath
    ) {
        if (xposed == null || clazz == null || !isFlutterJniClass(clazz.getName())) {
            return;
        }
        boolean hookedAny = false;
        for (Method method : clazz.getDeclaredMethods()) {
            String methodName = method.getName();
            if (!"updateJavaAssetManager".equals(methodName)
                    && !"runBundleAndSnapshotFromLibrary".equals(methodName)) {
                continue;
            }
            String key = "typeface-probe@" + clazz.getName() + "@"
                    + System.identityHashCode(clazz.getClassLoader()) + "@"
                    + System.identityHashCode(method);
            if (!HOOKED_CLASSES.add(key)) {
                continue;
            }
            try {
                xposed.hook(method)
                        .setExceptionMode(HookBackend.ExceptionMode.PROTECTIVE)
                        .intercept(chain -> {
                            if ("runBundleAndSnapshotFromLibrary".equals(method.getName())) {
                                logTypefaceManifest(
                                        packageName,
                                        chain.getArgs(),
                                        replacementFontPath);
                            }
                            DpisLog.i("DPIS_FONT Flutter typeface JNI callback: package="
                                    + packageName + ", method=" + method.getName()
                                    + ", args=" + describeTypefaceProbeArgs(chain.getArgs()));
                            bridgeProbe("DPIS_FONT Flutter typeface JNI callback: package="
                                    + packageName + ", method=" + method.getName());
                            Object result = chain.proceed();
                            DpisLog.i("DPIS_FONT Flutter typeface JNI callback returned: package="
                                    + packageName + ", method=" + method.getName());
                            return result;
                        });
                hookedAny = true;
                DpisLog.i("DPIS_FONT Flutter typeface JNI probe ready: package="
                        + packageName + ", method=" + method.toGenericString());
            } catch (Throwable throwable) {
                DpisLog.e("DPIS_FONT Flutter typeface JNI probe hook failed: package="
                        + packageName + ", method=" + method.toGenericString(), throwable);
            }
        }
        if (!hookedAny) {
            DpisLog.i("DPIS_FONT Flutter typeface JNI probe found no asset setup methods: package="
                    + packageName + ", class=" + clazz.getName());
        }
    }

    private static void logTypefaceManifest(
            String packageName,
            List<Object> args,
            String replacementFontPath
    ) {
        if (args == null) {
            return;
        }
        AssetManager assetManager = null;
        String assetRoot = "flutter_assets";
        for (Object arg : args) {
            if (arg instanceof AssetManager manager) {
                assetManager = manager;
            } else if (arg instanceof String value && "flutter_assets".equals(value)) {
                assetRoot = value;
            }
        }
        if (assetManager == null) {
            DpisLog.i("DPIS_FONT Flutter typeface manifest probe skipped: package="
                    + packageName + ", assetManagerMissing=true");
            return;
        }
        String manifest = null;
        for (Object arg : args) {
            if (!(arg instanceof String candidate) || candidate.isBlank()) {
                continue;
            }
            String candidateManifest = readAssetText(
                    assetManager, candidate + "/FontManifest.json");
            if (candidateManifest != null) {
                assetRoot = candidate;
                manifest = candidateManifest;
                break;
            }
        }
        if (manifest == null) {
            manifest = readAssetText(assetManager, assetRoot + "/FontManifest.json");
        }
        if (manifest == null) {
            DpisLog.i("DPIS_FONT Flutter typeface manifest probe failed: package="
                    + packageName + ", assetRoot=" + assetRoot);
            return;
        }
        installTypefaceDefaultFamilyOverlay(
                packageName, assetManager, assetRoot, manifest, replacementFontPath);
        DpisLog.i("DPIS_FONT Flutter typeface manifest observed: package="
                + packageName + ", assetRoot=" + assetRoot
                + ", manifestBytes=" + manifest.length());
        bridgeProbe("DPIS_FONT Flutter typeface manifest observed: package="
                + packageName + ", assetRoot=" + assetRoot);
    }

    // AssetManager.addAssetPath is required to add the temporary overlay on supported legacy releases.
    @SuppressWarnings("DiscouragedPrivateApi")
    private static void installTypefaceDefaultFamilyOverlay(
            String packageName,
            AssetManager assetManager,
            String assetRoot,
            String originalManifest,
            String replacementFontPath
    ) {
        String manifest = FlutterFontManifestTransformer.addDefaultFamilyIfMissing(
                originalManifest);
        if (manifest == null) {
            DpisLog.i("DPIS_FONT Flutter typeface default-family overlay skipped: package="
                    + packageName + ", reason=manifest-not-array");
            return;
        }
        if (manifest.equals(originalManifest.trim())) {
            DpisLog.i("DPIS_FONT Flutter typeface default-family overlay skipped: package="
                    + packageName + ", reason=default-family-already-declared");
            return;
        }
        synchronized (TYPEFACE_OVERLAY_LOCK) {
            if (TYPEFACE_OVERLAY_PATHS.containsKey(assetManager)) {
                return;
            }
            File overlay = null;
            Path privateOverlayDirectory = null;
            try {
                cleanupStaleTypefaceOverlays();
                Path tempDirectory = Paths.get(System.getProperty("java.io.tmpdir", "."));
                privateOverlayDirectory = Files.createTempDirectory(
                        tempDirectory,
                        TYPEFACE_OVERLAY_PREFIX + Process.myPid() + "_");
                overlay = File.createTempFile(
                        "overlay_", ".zip", privateOverlayDirectory.toFile());
                try (ZipOutputStream zip = new ZipOutputStream(
                        new java.io.BufferedOutputStream(
                                new java.io.FileOutputStream(overlay)))) {
                    writeZipEntry(zip, "assets/" + assetRoot + "/FontManifest.json",
                            manifest.getBytes(StandardCharsets.UTF_8));
                    // The native asset hook replaces this placeholder with the selected font bytes.
                    writeZipEntry(zip, "assets/" + assetRoot + "/dpis/typeface.ttf", new byte[0]);
                }
                Method addAssetPath = AssetManager.class.getDeclaredMethod(
                        "addAssetPath", String.class);
                addAssetPath.setAccessible(true);
                Object cookie = addAssetPath.invoke(assetManager, overlay.getAbsolutePath());
                if (cookie instanceof Integer value && value <= 0) {
                    DpisLog.i("DPIS_FONT Flutter typeface default-family overlay rejected: package="
                            + packageName + ", path=" + overlay.getAbsolutePath()
                            + ", cookie=" + value);
                    overlay.delete();
                    return;
                }
                // AssetManager owns the path for the process lifetime. Deleting it immediately
                // would make later lazy asset opens dependent on platform implementation details.
                overlay.deleteOnExit();
                TYPEFACE_OVERLAY_PATHS.put(assetManager, overlay.getAbsolutePath());
                verifyTypefaceOverlayVisibility(
                        packageName,
                        assetManager,
                        assetRoot,
                        manifest);
                DpisLog.i("DPIS_FONT Flutter typeface default-family overlay ready: package="
                        + packageName + ", path=" + overlay.getAbsolutePath()
                        + ", replacement=" + replacementFontPath
                        + ", cookie=" + cookie);
                bridgeProbe("DPIS_FONT Flutter typeface default-family overlay ready: package="
                        + packageName + ", cookie=" + cookie);
            } catch (Throwable throwable) {
                if (overlay != null && overlay.exists()) {
                    overlay.delete();
                }
                if (privateOverlayDirectory != null) {
                    privateOverlayDirectory.toFile().delete();
                }
                DpisLog.e("DPIS_FONT Flutter typeface default-family overlay failed: package="
                        + packageName, throwable);
            }
        }
    }

    private static void verifyTypefaceOverlayVisibility(
            String packageName,
            AssetManager assetManager,
            String assetRoot,
            String transformedManifest
    ) {
        String manifestPath = assetRoot + "/FontManifest.json";
        String placeholderPath = assetRoot + "/dpis/typeface.ttf";
        String visibleManifest = readAssetText(assetManager, manifestPath);
        boolean manifestVisible = transformedManifest.equals(visibleManifest);
        boolean placeholderVisible = assetExists(assetManager, placeholderPath);
        DpisLog.i("DPIS_FONT Flutter typeface overlay visibility: package="
                + packageName
                + ", manifestPath=" + manifestPath
                + ", manifestVisible=" + manifestVisible
                + ", placeholderPath=" + placeholderPath
                + ", placeholderVisible=" + placeholderVisible
                + ", transformedManifestBytes=" + transformedManifest.length()
                + ", visibleManifestBytes="
                + (visibleManifest == null ? 0 : visibleManifest.length()));
        bridgeProbe("DPIS_FONT Flutter typeface overlay visibility: package="
                + packageName
                + ", manifestVisible=" + manifestVisible
                + ", placeholderVisible=" + placeholderVisible);
    }

    private static boolean assetExists(AssetManager assetManager, String path) {
        try (InputStream input = assetManager.open(path, AssetManager.ACCESS_STREAMING)) {
            return input != null;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static void cleanupStaleTypefaceOverlays() {
        File tempDirectory = new File(System.getProperty("java.io.tmpdir", "."));
        File[] candidates = tempDirectory.listFiles((directory, name) ->
                name.startsWith(TYPEFACE_OVERLAY_PREFIX));
        if (candidates == null) {
            return;
        }
        long cutoff = System.currentTimeMillis() - STALE_TYPEFACE_OVERLAY_AGE_MS;
        for (File candidate : candidates) {
            if (candidate.lastModified() < cutoff && !deleteOverlayPath(candidate)) {
                DpisLog.i("DPIS_FONT Flutter typeface stale overlay cleanup skipped: path="
                        + candidate.getAbsolutePath());
            }
        }
    }

    private static boolean deleteOverlayPath(File path) {
        if (path.isDirectory()) {
            File[] children = path.listFiles();
            if (children == null) {
                return false;
            }
            for (File child : children) {
                if (!deleteOverlayPath(child)) {
                    return false;
                }
            }
        }
        return path.delete();
    }

    private static void writeZipEntry(ZipOutputStream zip, String path, byte[] content)
            throws IOException {
        zip.putNextEntry(new ZipEntry(path));
        zip.write(content);
        zip.closeEntry();
    }

    private static String readAssetText(AssetManager assetManager, String path) {
        try (InputStream input = assetManager.open(path, AssetManager.ACCESS_STREAMING)) {
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            byte[] buffer = new byte[1024];
            int count;
            while ((count = input.read(buffer)) != -1) {
                if (count > 0) {
                    output.write(buffer, 0, count);
                }
            }
            return new String(output.toByteArray(), StandardCharsets.UTF_8);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static String describeTypefaceProbeArgs(List<Object> args) {
        if (args == null || args.isEmpty()) {
            return "[]";
        }
        StringBuilder builder = new StringBuilder("[");
        for (int i = 0; i < args.size(); i++) {
            if (i > 0) {
                builder.append(", ");
            }
            Object value = args.get(i);
            if (value == null) {
                builder.append("null");
            } else {
                builder.append(value.getClass().getSimpleName());
                if (value instanceof String) {
                    builder.append('=').append(value);
                }
            }
        }
        return builder.append(']').toString();
    }
}
