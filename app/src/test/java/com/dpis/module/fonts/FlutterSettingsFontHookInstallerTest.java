package com.dpis.module.fonts;

import com.dpis.module.SourceSmokeTestPaths;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.util.DisplayMetrics;

import com.dpis.module.runtime.font.FlutterFontManifestTransformer;
import com.dpis.module.runtime.font.FlutterSettingsFontHookInstaller;

import org.junit.Test;

import java.lang.reflect.Method;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;

public class FlutterSettingsFontHookInstallerTest {
        @Test
        public void recognisesFlutterSettingsMessageBuilderClassOnly() {
                assertTrue(FlutterSettingsFontHookInstaller.isSettingsChannelClassForTest(
                                "io.flutter.embedding.engine.systemchannels.SettingsChannel"));
                assertTrue(FlutterSettingsFontHookInstaller.isMessageBuilderClassForTest(
                                "io.flutter.embedding.engine.systemchannels.SettingsChannel$MessageBuilder"));
                assertTrue(FlutterSettingsFontHookInstaller.isSettingsMessageBuilderClassForTest(
                                "io.flutter.embedding.engine.systemchannels.SettingsChannel$MessageBuilder"));
                assertFalse(FlutterSettingsFontHookInstaller.isMessageBuilderClassForTest(
                                "io.flutter.embedding.android.FlutterView"));
                assertTrue(FlutterSettingsFontHookInstaller.isFlutterViewClassForTest(
                                "io.flutter.embedding.android.FlutterView"));
                assertTrue(FlutterSettingsFontHookInstaller.isFlutterFragmentClassForTest(
                                "io.flutter.embedding.android.FlutterFragment"));
                assertTrue(FlutterSettingsFontHookInstaller.isFlutterJniClassForTest(
                                "io.flutter.embedding.engine.FlutterJNI"));
                assertTrue(FlutterSettingsFontHookInstaller.isFlutterEngineTypeNameForTest(
                                "io.flutter.embedding.engine.FlutterEngine"));
                assertFalse(FlutterSettingsFontHookInstaller.isFlutterEngineTypeNameForTest(
                                "io.flutter.embedding.android.FlutterView"));
        }

        @Test
        public void frameworkRetryWiringRetainsAppClassLoaderRetryEntry() throws Exception {
                String source = readSource("src/main/java/com/dpis/module/runtime/font/FlutterSettingsFontHookInstaller.java");

            assertTrue(source.contains("retryWithAppClassLoader("));
        }

        @Test
        public void typefaceOverlayUsesAndroidAssetManagerIntegration() throws Exception {
            String source = readSource("src/main/java/com/dpis/module/runtime/font/FlutterTypefaceOverlay.java");

                assertTrue(source.contains("installTypefaceDefaultFamilyOverlay("));
        }

        @Test
        public void manifestTransformerAddsDefaultFamilyWithoutDependingOnFormatting() {
                String transformed = FlutterFontManifestTransformer.addDefaultFamilyIfMissing(
                        " [ { \"family\" : \"HarmonyOS_Sans\", \"fonts\" : [] } ] ");

                assertNotNull(transformed);
                assertTrue(transformed.contains("\"family\":\"Roboto\""));
                assertTrue(transformed.contains("\"asset\":\"dpis/typeface.ttf\""));
        }

        @Test
        public void manifestTransformerDoesNotDuplicateExistingDefaultFamily() {
                String manifest = "[{\"family\":\"Roboto\",\"fonts\":[{\"asset\":\"fonts/Roboto.ttf\"}]}]";

                assertEquals(manifest,
                        FlutterFontManifestTransformer.addDefaultFamilyIfMissing(manifest));
        }

        @Test
        public void manifestTransformerRejectsMalformedManifest() {
                assertNull(FlutterFontManifestTransformer.addDefaultFamilyIfMissing(
                        "{\"family\":\"Roboto\"}"));
        }

        @Test
        public void frameworkAttachCallbackWiresLateFlutterSemanticHooks() throws Exception {
                String source = readSource("src/main/java/com/dpis/module/runtime/font/FlutterSettingsFontHookInstaller.java");

                assertTrue(source.contains("installFlutterViewAttachBridge("));
        }

        @Test
        public void recognisesSupportedSettingsMethods() throws Exception {
                Method textScale = FakeMessageBuilder.class.getDeclaredMethod(
                                "setTextScaleFactor", float.class);
                Method displayMetrics = FakeMessageBuilder.class.getDeclaredMethod(
                                "setDisplayMetrics", DisplayMetrics.class);
                Method wrong = FakeMessageBuilder.class.getDeclaredMethod(
                                "setTextScaleFactor", double.class);

                assertTrue(FlutterSettingsFontHookInstaller.isSetTextScaleFactorMethodForTest(textScale));
                assertTrue(FlutterSettingsFontHookInstaller.isSetDisplayMetricsMethodForTest(displayMetrics));
                assertFalse(FlutterSettingsFontHookInstaller.isSetTextScaleFactorMethodForTest(wrong));
        }

        @Test
        public void recognisesFlutterJniPlatformMessageMethods() throws Exception {
                Method dispatch = FakeFlutterJni.class.getDeclaredMethod(
                                "dispatchPlatformMessage", String.class, ByteBuffer.class, int.class, int.class);
                Method nativeDispatch = FakeFlutterJni.class.getDeclaredMethod(
                                "nativeDispatchPlatformMessage", long.class, String.class,
                                ByteBuffer.class, int.class, int.class);
                Method wrong = FakeFlutterJni.class.getDeclaredMethod(
                                "dispatchPlatformMessage", String.class, byte[].class, int.class, int.class);

                assertTrue(FlutterSettingsFontHookInstaller
                                .isPlatformMessageDispatchMethodForTest(dispatch));
                assertTrue(FlutterSettingsFontHookInstaller
                                .isPlatformMessageDispatchMethodForTest(nativeDispatch));
                assertFalse(FlutterSettingsFontHookInstaller
                                .isPlatformMessageDispatchMethodForTest(wrong));
        }

        @Test
        public void rewritesFlutterSettingsJsonTextScaleFactor() {
                byte[] payload = "{\"textScaleFactor\":1.0,\"platformBrightness\":\"light\"}"
                                .getBytes(StandardCharsets.UTF_8);
                ByteBuffer buffer = ByteBuffer.allocateDirect(payload.length);
                buffer.put(payload);
                buffer.flip();

                ByteBuffer adjusted = FlutterSettingsFontHookInstaller
                                .replaceSettingsTextScaleFactorForTest(buffer, payload.length, 3.0f);

                assertNotNull(adjusted);
                byte[] adjustedBytes = new byte[adjusted.remaining()];
                adjusted.get(adjustedBytes);
                String json = new String(adjustedBytes, StandardCharsets.UTF_8);
                assertTrue(json.contains("\"textScaleFactor\":3"));
                assertTrue(json.contains("\"platformBrightness\":\"light\""));
        }

        @Test
        public void displayMetricsClonePreservesDensityAndAppliesTargetScaledDensity() {
                DisplayMetrics metrics = new DisplayMetrics();
                metrics.densityDpi = 480;
                metrics.density = 3.0f;
                metrics.scaledDensity = 3.0f;

                DisplayMetrics adjusted = FlutterSettingsFontHookInstaller.cloneWithTargetScaledDensityForTest(metrics,
                                3.0f);

                assertEquals(480, adjusted.densityDpi);
                assertEquals(3.0f, adjusted.density, 0.0001f);
                assertEquals(9.0f, adjusted.scaledDensity, 0.0001f);
                assertEquals(3.0f, metrics.scaledDensity, 0.0001f);
        }

        @Test
        public void displayMetricsCloneUsesAbsoluteTargetInsteadOfMultiplyingExistingScale() {
                DisplayMetrics metrics = new DisplayMetrics();
                metrics.densityDpi = 480;
                metrics.density = 3.0f;
                metrics.scaledDensity = 6.0f;

                DisplayMetrics adjusted = FlutterSettingsFontHookInstaller.cloneWithTargetScaledDensityForTest(metrics,
                                3.0f);

                assertEquals(9.0f, adjusted.scaledDensity, 0.0001f);
                assertEquals(6.0f, metrics.scaledDensity, 0.0001f);
        }

        private static final class FakeMessageBuilder {
                Object setTextScaleFactor(float textScaleFactor) {
                        return textScaleFactor;
                }

                Object setTextScaleFactor(double textScaleFactor) {
                        return textScaleFactor;
                }

                Object setDisplayMetrics(DisplayMetrics displayMetrics) {
                        return displayMetrics;
                }
        }

        private static final class FakeFlutterJni {
                void dispatchPlatformMessage(String channel, ByteBuffer message,
                                int position, int responseId) {
                }

                void nativeDispatchPlatformMessage(long shellHolder, String channel,
                                ByteBuffer message, int position,
                                int responseId) {
                }

                void dispatchPlatformMessage(String channel, byte[] message,
                                int position, int responseId) {
                }
        }

        private static String readSource(String relativePath) throws Exception {
                return SourceSmokeTestPaths.read(relativePath);
        }

}
