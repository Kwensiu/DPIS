package io.github.kwensiu.dpis.fonts.runtime

import android.graphics.Typeface
import io.github.kwensiu.dpis.SourceSmokeTestPaths
import io.github.kwensiu.dpis.runtime.font.TypefaceOverrideHookInstaller
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TypefaceOverrideHookInstallerTest {
    @Test
    fun explicitStyleWinsWhenPresent() {
        assertEquals(Typeface.BOLD, TypefaceOverrideHookInstaller.resolveStyleForTest(Typeface.ITALIC, Typeface.BOLD))
    }

    @Test
    fun originalTypefaceStyleIsUsedWhenExplicitStyleMissing() {
        assertEquals(Typeface.BOLD_ITALIC, TypefaceOverrideHookInstaller.resolveStyleForTest(Typeface.BOLD_ITALIC, null))
    }

    @Test
    fun normalStyleIsUsedWhenNoStyleExists() {
        assertEquals(Typeface.NORMAL, TypefaceOverrideHookInstaller.resolveStyleForTest(null, null))
    }

    @Test
    fun nullBaseTypefaceReturnsOriginalTypeface() {
        assertEquals(
            Typeface.DEFAULT_BOLD,
            TypefaceOverrideHookInstaller.resolveReplacementForTest(null, Typeface.DEFAULT_BOLD),
        )
    }

    @Test
    fun replacementStylePrefersExplicitStyle() {
        assertEquals(
            Typeface.ITALIC,
            TypefaceOverrideHookInstaller.resolveReplacementStyleForTest(Typeface.BOLD, Typeface.ITALIC),
        )
    }

    @Test
    fun replacementStyleUsesNormalWhenOriginalMissing() {
        assertEquals(Typeface.NORMAL, TypefaceOverrideHookInstaller.resolveReplacementStyleForTest(null, null))
    }

    @Test
    fun installersFallbackToPublishedFontFile() {
        val sources =
            listOf(
                installerSource(),
                SourceSmokeTestPaths.read(
                    "src/legacy/java/io/github/kwensiu/dpis/runtime/font/TypefaceHooks.kt",
                ),
            )

        for (source in sources) {
            assertTrue(source.contains("PublishedFontFileResolver.candidates(typefaceId)"))
            assertTrue(source.contains("FontFileFallbackLoader.load("))
            assertTrue(source.contains("SystemFontRegistry.loadTypeface(typefaceId)"))
            assertTrue(source.contains("ProviderTypefaceLoader.load(typefaceId, ttcIndex)"))
            assertTrue(source.contains("TypefaceLoader::load"))
        }
    }

    @Test
    fun modernInstallerAcceptsResolvedPlanTypefaceId() {
        val source = installerSource()

        assertTrue(source.contains("targetTypefaceId: String?"))
        assertTrue(source.contains("var typefaceId = targetTypefaceId"))
        assertTrue(source.contains("store.getTargetTypefaceId(packageName)"))
        assertTrue(source.contains("target typeface loaded"))
        assertTrue(source.contains("system typeface unavailable"))
        val sources =
            listOf(
                source,
                SourceSmokeTestPaths.read("src/legacy/java/io/github/kwensiu/dpis/runtime/font/TypefaceHooks.kt"),
            )
        for (installer in sources) {
            val systemLoad = installer.indexOf("SystemFontRegistry.loadTypeface(typefaceId)")
            val unavailable = installer.indexOf("if (SystemFontRegistry.isSystemFontId(typefaceId))", systemLoad)
            val importedLoad = installer.indexOf("Face.fromLegacyId(typefaceId)", unavailable)

            assertTrue(systemLoad >= 0)
            assertTrue(unavailable > systemLoad)
            assertTrue(importedLoad > unavailable)
            assertTrue(installer.substring(unavailable, importedLoad).contains("return null"))
        }
    }

    @Test
    fun modernInstallerGuardIsScopedToCurrentProcess() {
        val source = installerSource()

        assertTrue(source.contains("installedPid"))
        assertTrue(source.contains("ProcessScopedInstallGate.isInstalledForCurrentProcess"))
        assertTrue(source.contains("ProcessScopedInstallGate.currentPid()"))
    }

    @Test
    fun modernInstallerLogsFirstReplacementHits() {
        val source = installerSource()

        assertTrue(source.contains("replacement hit: package="))
        assertTrue(source.contains("TextView.setTypeface(Typeface)"))
        assertTrue(source.contains("TextView.setTypeface(Typeface,int)"))
        assertTrue(source.contains("Paint.setTypeface"))
    }

    @Test
    fun modernInstallerRecordsStableTypefaceDiagnosticStages() {
        val source = installerSource()

        assertTrue(source.contains("RuntimeEvents.recordTypeface("))
        assertTrue(source.contains("\"source_provider_loaded\""))
        assertTrue(source.contains("\"source_fallback_loaded\""))
        assertTrue(source.contains("\"hook_installed\""))
        assertTrue(source.contains("\"replacement_hit\""))
        assertTrue(source.contains("\"load_failed\""))
    }

    @Test
    fun modernInstallerRecordsLoadSourceAndTtcIndex() {
        val source = installerSource()

        assertTrue(source.contains("\"load_source\""))
        assertTrue(source.contains("source=\" + source"))
        assertTrue(source.contains("ttcIndex=\" + ttcIndex"))
        assertTrue(source.contains("loadSource=\" + loadSourceFor"))
        assertTrue(source.contains("ttcIndex=\" + ttcIndexFor"))
    }

    @Test
    fun modernTypefaceEventsReachRuntimeTransport() {
        val source = SourceSmokeTestPaths.read("src/main/java/io/github/kwensiu/dpis/diagnostics/RuntimeEvents.kt")

        assertTrue(source.contains("fun recordTypeface("))
        assertTrue(source.contains("recordStructured(packageName, \"typeface\", stage, \"I\", message)"))
    }

    @Test
    fun modernInstallerAppliesTypefaceWhenTextViewAttaches() {
        val source = installerSource()
        val policy = SourceSmokeTestPaths.read("src/main/java/io/github/kwensiu/dpis/runtime/font/TypefaceOverridePolicy.kt")

        assertTrue(source.contains("installTextViewAttachHook("))
        assertTrue(policy.contains("getDeclaredMethod(\"onAttachedToWindow\")"))
        assertTrue(policy.contains("View::class.java.getDeclaredMethod(\"onAttachedToWindow\")"))
        assertTrue(source.contains("TextView.onAttachedToWindow"))
        assertTrue(source.contains("TextView attach hook ready"))
    }

    @Test
    fun modernInstallerAppliesTypefaceWhenTextViewDraws() {
        val source = installerSource()

        assertTrue(source.contains("installTextViewDrawHook("))
        assertTrue(source.contains("getDeclaredMethod(\"onDraw\", Canvas::class.java)"))
        assertTrue(source.contains("TextView.onDraw"))
        assertTrue(source.contains("TextView draw hook ready"))
    }

    @Test
    fun parseTtcIndexFromIdExtractsOnlyNonnegativeIndices() {
        assertEquals(2, TypefaceOverrideHookInstaller.parseTtcIndexFromIdForTest("font_abcd1234_ttc_2"))
        assertEquals(127, TypefaceOverrideHookInstaller.parseTtcIndexFromIdForTest("font_abcd1234_ttc_127"))
        assertEquals(0, TypefaceOverrideHookInstaller.parseTtcIndexFromIdForTest("font_abcd1234"))
        assertEquals(0, TypefaceOverrideHookInstaller.parseTtcIndexFromIdForTest("font_abcd1234_ttc_"))
        assertEquals(0, TypefaceOverrideHookInstaller.parseTtcIndexFromIdForTest("font_abcd1234_ttc_-1"))
    }

    private fun installerSource() =
        SourceSmokeTestPaths.read("src/main/java/io/github/kwensiu/dpis/runtime/font/TypefaceOverrideHookInstaller.kt")
}
