package io.github.kwensiu.dpis.fonts

import io.github.kwensiu.dpis.FakePrefs
import io.github.kwensiu.dpis.SourceSmokeTestPaths

import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import io.github.kwensiu.dpis.config.ConfigSnapshot
import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.config.PackageConfigSnapshot
import io.github.kwensiu.dpis.config.PerAppDisplayConfig
import io.github.kwensiu.dpis.config.PerAppDisplayConfigSource
import io.github.kwensiu.dpis.config.PerAppDisplayConfigSource.PackageFallbackProvider
import io.github.kwensiu.dpis.config.PerAppDisplayConfigSource.SnapshotProvider
import io.github.kwensiu.dpis.diagnostics.DpisLog
import io.github.kwensiu.dpis.fonts.runtime.FontApplyMode
import io.github.kwensiu.dpis.fonts.hookdomain.Registry
import io.github.kwensiu.dpis.hooks.HookDomainOverride
import io.github.kwensiu.dpis.hyperos.HyperOsRustProcessArgPolicy
import io.github.kwensiu.dpis.runtime.font.HyperOsFlutterFontBridge
import io.github.kwensiu.dpis.runtime.font.HyperOsFlutterFontHookInstaller
import io.github.kwensiu.dpis.runtime.hyperos.HyperOsRustProcessHookInstaller
import io.github.kwensiu.dpis.viewport.ViewportApplyMode
import io.github.kwensiu.dpis.viewport.ViewportPropertyBridge.parseOverrideValueForTest
import io.github.kwensiu.dpis.viewport.ViewportPropertyBridge.propertyNameForPackage
import org.junit.Assert
import org.junit.Test
import java.io.File
import java.lang.reflect.Modifier
import java.nio.file.Files
import kotlin.math.max


class HyperOsFlutterFontHookConfigTest {
    @Test
    fun experimentalHookDefaultsOffAndPersists() {
        val store = DpisConfigStore(FakePrefs())

        Assert.assertFalse(store.isFlutterFontHookEnabled)
        Assert.assertFalse(store.isFlutterSettingsFontHookEnabled)
        Assert.assertFalse(store.isHyperOsFlutterFontHookEnabled)

        Assert.assertTrue(store.setFlutterFontHookEnabled(true))
        Assert.assertTrue(store.setFlutterSettingsFontHookEnabled(true))
        Assert.assertTrue(store.setHyperOsFlutterFontHookEnabled(true))
        Assert.assertTrue(store.isFlutterFontHookEnabled)
        Assert.assertTrue(store.isFlutterSettingsFontHookEnabled)
        Assert.assertTrue(store.isHyperOsFlutterFontHookEnabled)
    }

    @Test
    fun bridgePropertyNameUsesStablePackageHash() {
        Assert.assertEquals(
            "debug.dpis.font.0.a55b5fe1",
            HyperOsFlutterFontBridge.propertyNameForPackage("com.miui.gallery", 0)
        )
    }

    @Test
    fun bridgeForcePropertyNameUsesStablePackageHash() {
        Assert.assertEquals(
            "debug.dpis.forcefont.0.a55b5fe1",
            HyperOsFlutterFontBridge.forcePropertyNameForPackage("com.miui.gallery", 0)
        )
    }

    @Test
    fun bridgeCompatFontPropertyNameUsesStablePackageHash() {
        Assert.assertEquals(
            "debug.dpis.compatfont.0.a55b5fe1",
            HyperOsFlutterFontBridge.compatFontPropertyNameForPackage("com.miui.gallery", 0)
        )
    }

    @Test
    fun bridgeTypefacePropertyNameUsesStablePackageHash() {
        Assert.assertEquals(
            "debug.dpis.typeface.0.a55b5fe1",
            HyperOsFlutterFontBridge.typefacePropertyNameForPackage("com.miui.gallery", 0)
        )
        Assert.assertEquals(
            "persist.debug.dpis.typeface.0.a55b5fe1",
            HyperOsFlutterFontBridge.persistentTypefacePropertyNameForPackage("com.miui.gallery", 0)
        )
    }

    @Test
    fun legacyFactoryWiresTargetUserIntoPropertyTransport() {
        // Loading XSharedPreferences needs the Legacy Xposed runtime; keep one wiring anchor.
        val factory =
            readSource("src/legacy/java/io/github/kwensiu/dpis/runtime/legacy/XSharedPreferencesConfigStoreFactory.kt")
        Assert.assertTrue(factory.contains("RuntimePropertyConfigPreferences(packageName, route, ownerUserId)"))
    }

    @Test
    fun viewportBridgePropertyNameUsesStablePackageHash() {
        Assert.assertEquals(
            "debug.dpis.vp.0.a55b5fe1",
            propertyNameForPackage("com.miui.gallery", 0)
        )
    }

    @Test
    fun viewportBridgeParsesPositiveOverrideAndExplicitClear() {
        Assert.assertEquals(300, parseOverrideValueForTest("300"))
        Assert.assertEquals(0, parseOverrideValueForTest("0"))
        Assert.assertNull(parseOverrideValueForTest(""))
        Assert.assertNull(parseOverrideValueForTest("abc"))
    }

    @Test
    fun rustProcessProxyFallsBackToSiblingPath() {
        val proxyPath = HyperOsRustProcessHookInstaller.resolveProxyLibraryPathForTest(
            "/missing/MIUIGallery/lib/arm64/libapp_gallery.so"
        )

        Assert.assertNull(proxyPath)
    }

    @Test
    @Throws(Exception::class)
    fun bridgeDoesNotClearRustTargetWhenUiHookSwitchIsOff() {
        val method = HyperOsFlutterFontBridge::class.java.getDeclaredMethod(
            "shouldClearOnPublishTargetSkipForTest",
            String::class.java,
            PerAppDisplayConfig::class.java
        )
        method.isAccessible = true
        val config = PerAppDisplayConfig(
            "com.miui.gallery", null,
            300, FontApplyMode.SYSTEM_EMULATION, false
        )

        val shouldClear = method.invoke(null, "com.miui.gallery", config) as Boolean

        Assert.assertFalse(shouldClear)
    }

    @Test
    fun rustProcessLookupUsesTheTargetActivityUser() {
        val requestedUsers = mutableListOf<Int>()
        val source = PerAppDisplayConfigSource(
            SnapshotProvider { ConfigSnapshot.empty() },
            PackageFallbackProvider { packageName, userId ->
                requestedUsers += userId
                PackageConfigSnapshot(
                    packageName,
                    true,
                    null,
                    ViewportApplyMode.OFF,
                    300,
                    FontApplyMode.FIELD_REWRITE,
                    null,
                    false,
                    false,
                    true,
                    HookDomainOverride(
                        true,
                        setOf(Registry.ID_HYPEROS_NATIVE_FLUTTER),
                        emptySet(),
                    ),
                )
            },
        )
        val activityInfo = ActivityInfo().apply {
            packageName = "com.miui.gallery"
            applicationInfo = ApplicationInfo().also {
                it.packageName = packageName
                it.uid = 999 * 100000 + 10042
            }
        }
        val args = MutableList<Any?>(22) { null }.apply {
            this[HyperOsRustProcessArgPolicy.PACKAGE_NAME_INDEX] = "com.miui.gallery"
            this[2] = activityInfo
            this[HyperOsRustProcessArgPolicy.BINARY_PATH_INDEX] = "/missing/libapp.so"
            this[HyperOsRustProcessArgPolicy.ENVIRONMENTS_INDEX] = ""
        }

        HyperOsRustProcessHookInstaller.applyEnvironmentArgsForLegacy(source, args)

        Assert.assertEquals(listOf(999), requestedUsers)
    }

    @Test
    fun rustProcessLookupFailsClosedWithoutPackageAssociatedUid() {
        val fallbackCalls = mutableListOf<String>()
        val source = PerAppDisplayConfigSource(
            SnapshotProvider { ConfigSnapshot.empty() },
            PackageFallbackProvider { packageName, _ ->
                fallbackCalls += packageName
                null
            },
        )
        val args = MutableList<Any?>(22) { null }.apply {
            this[HyperOsRustProcessArgPolicy.PACKAGE_NAME_INDEX] = "com.miui.gallery"
            this[HyperOsRustProcessArgPolicy.BINARY_PATH_INDEX] = "/data/app/libapp.so"
            this[HyperOsRustProcessArgPolicy.ENVIRONMENTS_INDEX] = ""
        }

        val result = HyperOsRustProcessHookInstaller.applyEnvironmentArgsForLegacy(source, args)

        Assert.assertNull(result)
        Assert.assertTrue(fallbackCalls.isEmpty())
    }

    @Test
    fun rustProcessEnvironmentRequiresNativeDomain() {
        val source = PerAppDisplayConfigSource(
            SnapshotProvider { ConfigSnapshot.empty() },
            PackageFallbackProvider { packageName, _ ->
                PackageConfigSnapshot(
                    packageName,
                    true,
                    null,
                    ViewportApplyMode.OFF,
                    300,
                    FontApplyMode.FIELD_REWRITE,
                    null,
                    false,
                    false,
                    false,
                    HookDomainOverride(
                        true,
                        setOf(Registry.ID_RESOURCES_FONT),
                        emptySet(),
                    ),
                )
            },
        )

        val result = HyperOsRustProcessHookInstaller.applyEnvironmentArgsForLegacy(
            source,
            mutableListOf<Any?>(
                "ignored",
                "com.miui.gallery",
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                "/data/app/MIUIGallery/lib/arm64/libapp_gallery.so",
                ""
            )
        )

        Assert.assertNull(result)
    }

    @Test
    fun flutterNativeMethodsKeepJniSignatures() {
        val nativeMethods =
            HyperOsFlutterFontHookInstaller::class.java.declaredMethods
                .filter { Modifier.isNative(it.modifiers) }
                .associateBy { it.name }

        val expected =
            mapOf(
                "configure" to
                    arrayOf(
                        String::class.java,
                        Int::class.javaPrimitiveType,
                        Boolean::class.javaPrimitiveType,
                        Class::class.java,
                    ),
                "configureTypeface" to arrayOf(String::class.java, String::class.java),
                "clearTypeface" to emptyArray(),
                "onRuntimeLibraryLoaded" to arrayOf(String::class.java, String::class.java),
                "genericFlutterProbeStatus" to arrayOf(String::class.java, String::class.java),
            )
        expected.forEach { (name, parameterTypes) ->
            val method = nativeMethods[name]
            Assert.assertNotNull("Missing native method $name", method)
            method!!
            Assert.assertTrue("$name must remain static", Modifier.isStatic(method.modifiers))
            Assert.assertArrayEquals(parameterTypes, method.parameterTypes)
        }
        Assert.assertEquals(
            Boolean::class.javaPrimitiveType,
            nativeMethods.getValue("configureTypeface").returnType,
        )
        Assert.assertEquals(
            String::class.java,
            nativeMethods.getValue("genericFlutterProbeStatus").returnType,
        )
        val logInfo = DpisLog::class.java.getDeclaredMethod("i", String::class.java)
        Assert.assertTrue(Modifier.isStatic(logInfo.modifiers))
        Assert.assertEquals(Void.TYPE, logInfo.returnType)
        val nativeSource = readSource("src/main/cpp/dpis_native.cpp")
        nativeMethods.values.forEach { method ->
            val owner = method.declaringClass.name.replace('.', '_')
            val export = "Java_${owner}_${method.name}"
            Assert.assertTrue("Missing JNI export $export", nativeSource.contains("$export("))
        }
        val installer = readSource("src/main/java/io/github/kwensiu/dpis/runtime/font/HyperOsFlutterFontHookInstaller.kt")
        listOf(
            "nativeCall(\"configureTypeface package=",
            "nativeCall(\"clearTypeface\")",
            "nativeCall(\"configure package=",
            "nativeCall(\"onRuntimeLibraryLoaded package=",
            "nativeCall(\"genericFlutterProbeStatus\")",
        ).forEach { stage ->
            Assert.assertTrue("Missing JNI diagnostic boundary $stage", installer.contains(stage))
        }
        val diagnostics = readSource("src/main/java/io/github/kwensiu/dpis/runtime/font/FlutterNativeLibrary.kt")
        Assert.assertTrue(diagnostics.contains("sameClassLoader="))
        Assert.assertTrue(diagnostics.contains("Flutter native JNI call failed:"))
        Assert.assertTrue(diagnostics.contains("System.loadLibrary(\"dpis_native\")"))
        Assert.assertTrue(diagnostics.contains("System.load(path)"))
    }

    @Test
    @Throws(Exception::class)
    fun flutterStartupAndPackageReadyShareCandidateAndFaceResolution() {
        val startup = readSource("src/main/java/io/github/kwensiu/dpis/runtime/application/AppProcessHookInstaller.kt")
        val installer = readSource("src/main/java/io/github/kwensiu/dpis/runtime/font/HyperOsFlutterFontHookInstaller.kt")
        val supplement = readSource("src/main/java/io/github/kwensiu/dpis/runtime/installation/PackageReadySupplements.kt")

        val probeCall = startup.indexOf("HyperOsFlutterFontHookInstaller.installTypefaceProbe(")
        Assert.assertTrue(probeCall >= 0)
        Assert.assertTrue(startup.substring(probeCall).take(180).contains("packagePlan.targetTypefaceId"))
        Assert.assertTrue(startup.substring(probeCall).take(240).contains("fontLibrary"))
        Assert.assertTrue(installer.contains("fun resolveTypefaceAsset("))
        Assert.assertFalse(installer.contains("fontLibrary == null || packageName.isNullOrBlank()"))
        // Native scale state is JNI-owned and cannot be exercised in this JVM source-wiring test.
        val typefaceProbe =
            installer.substringAfter("fun installTypefaceProbe(")
                .substringBefore("fun resolveTypefaceAsset(")
        Assert.assertTrue(
            typefaceProbe.contains("installProbes(xposed, packageName, \"typeface\", configurationApplied = false)") &&
                !typefaceProbe.contains("installConfigured("),
        )
        Assert.assertTrue(installer.contains("FlutterProcessCacheDirectory.withDirectory(xposed, packageName)"))
        Assert.assertTrue(supplement.contains("FlutterProcessCacheDirectory.withDirectory("))
        Assert.assertTrue(supplement.contains("HyperOsFlutterFontHookInstaller.resolveTypefaceAsset("))
        Assert.assertTrue(supplement.contains("configureTypefaceAssetReplacement("))
        Assert.assertTrue(supplement.contains("HyperOsFlutterFontHookInstaller.clearTypefaceAssetReplacement()"))
        Assert.assertTrue(installer.contains("clearTypefaceAssetReplacement()"))
    }

    @Test
    fun genericFlutterNameDetectionCoversRuntimeAndPathForms() {
        Assert.assertTrue(HyperOsFlutterFontHookInstaller.isFlutterLibraryNameForTest("flutter"))
        Assert.assertTrue(HyperOsFlutterFontHookInstaller.isFlutterLibraryNameForTest("libflutter.so"))
        Assert.assertTrue(
            HyperOsFlutterFontHookInstaller.isFlutterLibraryNameForTest(
                "/data/app/example/lib/arm64/libflutter.so"
            )
        )
        Assert.assertTrue(
            HyperOsFlutterFontHookInstaller.isFlutterLibraryNameForTest(
                "libhyper_os_flutter.so"
            )
        )
        Assert.assertFalse(HyperOsFlutterFontHookInstaller.isFlutterLibraryNameForTest("webviewchromium"))
    }

    @Test
    fun flutterViewClassNameDetectionCoversFlutterEmbeddingAndPlugins() {
        Assert.assertTrue(
            HyperOsFlutterFontHookInstaller.isFlutterViewClassNameForTest(
                "io.flutter.embedding.android.FlutterView"
            )
        )
        Assert.assertTrue(
            HyperOsFlutterFontHookInstaller.isFlutterViewClassNameForTest(
                "com.pichillilorenzo.flutter_inappwebview_android.webview.InAppWebView"
            )
        )
        Assert.assertFalse(
            HyperOsFlutterFontHookInstaller.isFlutterViewClassNameForTest(
                "android.widget.TextView"
            )
        )
    }

    @Test
    fun genericFlutterProbeStatusParserReadsBaseAddress() {
        val status = ("Generic Flutter font probe: process=p package=p source=s"
                + " handle=0 base=123456 configured=1 enabled=1"
                + " targetFontScalePercent=300 status=detected-not-hooked")

        Assert.assertEquals(
            123456L,
            HyperOsFlutterFontHookInstaller.parseFlutterBaseForTest(status)
        )
        Assert.assertEquals(0L, HyperOsFlutterFontHookInstaller.parseFlutterBaseForTest("base=bad"))
        Assert.assertEquals(0L, HyperOsFlutterFontHookInstaller.parseFlutterBaseForTest(null))
    }

    @Test
    fun mapsStartAddressParserReadsExecutableMappingBase() {
        val line = ("6f60e60000-6f6189f000 r-xp 00000000 fe:4f 2284291"
                + " /data/app/example/lib/arm64/libflutter.so")

        Assert.assertEquals(
            0x6f60e60000L,
            HyperOsFlutterFontHookInstaller.parseMapsStartAddressForTest(line)
        )
        Assert.assertEquals(0L, HyperOsFlutterFontHookInstaller.parseMapsStartAddressForTest("bad"))
    }

    @Test
    fun nativeLoaderCanResolveExtractedModuleLibraryFromLsposedClassLoaderText() {
        val text = ("LspModuleClassLoader[module=/data/app/~~id==/"
                + "io.github.kwensiu.dpis-abcd==/base.apk, nativeLibraryDirectories=[]]")

        Assert.assertEquals(
            "/data/app/~~id==/io.github.kwensiu.dpis-abcd==/base.apk",
            HyperOsFlutterFontHookInstaller.parseModuleApkPathForTest(text)
        )
        Assert.assertEquals(
            "arm64",
            HyperOsFlutterFontHookInstaller.nativeDirectoryNamesForAbi("arm64-v8a")[0]
        )
        Assert.assertEquals(
            "arm",
            HyperOsFlutterFontHookInstaller.nativeDirectoryNamesForAbi("armeabi-v7a")[0]
        )
        Assert.assertEquals(
            "x86",
            HyperOsFlutterFontHookInstaller.nativeDirectoryNamesForAbi("x86")[0]
        )
    }

    @Test
    @Throws(Exception::class)
    fun nativeCreateHookScalesWeatherCreateFontRegisters() {
        val source: String = readSource("src/main/cpp/dpis_native.cpp")

        val createScale = source.indexOf("bl dpis_create_scaled_d0")
        val createTrampoline = source.substring(max(0, createScale - 300), createScale + 180)
        Assert.assertTrue(source.contains("double create_observed_scale(double observed_scale)"))
        Assert.assertTrue(source.contains("return 1.0;"))
        Assert.assertTrue(createTrampoline.contains("ldr d0, [sp, #80]"))
        Assert.assertTrue(createTrampoline.contains("bl dpis_create_scaled_d0"))
        Assert.assertTrue(createTrampoline.contains("fmul d0, d0, d1"))
    }

    @Test
    @Throws(Exception::class)
    fun weatherNativeProxyFallsBackToSiblingOriginalLibrary() {
        val source: String = readSource("src/main/cpp/dpis_native.cpp")

        Assert.assertTrue(source.contains("sibling_original_rust_binary_path()"))
        Assert.assertTrue(source.contains("uses_configuration_got_route()"))
        Assert.assertTrue(source.contains("DPIS_NATIVE_ROUTE"))
        Assert.assertTrue(source.contains("CONFIGURATION_GOT"))
        Assert.assertTrue(source.contains("libweather_app.so"))
        Assert.assertTrue(source.contains("path == \"0\""))
    }

    @Test
    @Throws(Exception::class)
    fun weatherGotHookValidatesOriginalSlotBeforePatching() {
        val source: String = readSource("src/main/cpp/dpis_native.cpp")

        Assert.assertTrue(source.contains("is_weather_configuration_font_scale_slot"))
        Assert.assertTrue(source.contains("GOT hook skipped: unexpected slot"))
        Assert.assertTrue(source.contains("describe_symbol(*slot)"))
        Assert.assertTrue(source.contains("kHyperOsAppPublicLibrary"))
        Assert.assertTrue(source.contains("ends_with(info.dli_fname, kHyperOsAppPublicLibrary)"))
        Assert.assertTrue(
            source.indexOf("is_weather_configuration_font_scale_slot(*slot)")
                    < source.indexOf("*slot = reinterpret_cast<void *>(Configuration_get_font_scale)")
        )
    }

    @Test
    @Throws(Exception::class)
    fun rustProcessProxyRejectsEmptySiblingPlaceholder() {
        val dir = Files.createTempDirectory("dpis-rust-proxy").toFile()
        val original = File(dir, "libweather_app.so")
        val proxy = File(dir, "libdpis_native.so")
        Assert.assertTrue(original.createNewFile())
        Assert.assertTrue(proxy.createNewFile())

        val proxyPath =
            HyperOsRustProcessHookInstaller.resolveProxyLibraryPathForTest(
                original.absolutePath,
            )

        Assert.assertNull(proxyPath)
    }

    companion object {
        @Throws(Exception::class)
        private fun readSource(relativePath: String?): String {
            return SourceSmokeTestPaths.read(relativePath)
        }
    }
}
