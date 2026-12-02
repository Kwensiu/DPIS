package com.dpis.module.runtime.resources

import android.content.res.Configuration
import com.dpis.module.fonts.FontApplyMode
import com.dpis.module.hooks.ProcessRuntimeSnapshotRegistry
import com.dpis.module.viewport.platform.resources.impl.ResourcesImplHookInstaller
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/**
 * Pins the diagnostic classification of one `updateConfiguration` replay.
 *
 * The counter answers a question no hook-timing aggregate can: on this replay, did the incoming
 * configuration already carry DPIS's target font scale, or did DPIS still have to rewrite it.
 * That is what decides whether a replay-skip guard could ever be correct.
 */
class ResourcesImplHookInstallerReplayTest {
    @Before
    fun setUp() {
        ProcessRuntimeSnapshotRegistry.clearForTest()
    }

    @After
    fun tearDown() {
        ProcessRuntimeSnapshotRegistry.clearForTest()
    }

    @Test
    fun classifiesAReplayThatAlreadyCarriesTheTargetScale() {
        installFontTarget(PACKAGE, TARGET_PERCENT)

        val classification = ResourcesImplHookInstaller.classifyConfigurationReplay(
            PACKAGE,
            configuration(fontScale = TARGET_PERCENT / 100.0f),
        )

        assertEquals("font_already_target", classification)
    }

    @Test
    fun classifiesAReplayThatStillNeedsTheRewrite() {
        installFontTarget(PACKAGE, TARGET_PERCENT)

        val classification = ResourcesImplHookInstaller.classifyConfigurationReplay(
            PACKAGE,
            configuration(fontScale = 1.0f),
        )

        assertEquals("font_needs_rewrite", classification)
    }

    @Test
    fun treatsAFloatWithinEpsilonAsAlreadyAtTarget() {
        installFontTarget(PACKAGE, TARGET_PERCENT)

        val classification = ResourcesImplHookInstaller.classifyConfigurationReplay(
            PACKAGE,
            configuration(fontScale = TARGET_PERCENT / 100.0f + 0.00001f),
        )

        assertEquals("font_already_target", classification)
    }

    /** A package without a font decision must not be reported as a rewrite. */
    @Test
    fun classifiesNothingWhenNoFontTargetIsPublished() {
        val classification = ResourcesImplHookInstaller.classifyConfigurationReplay(
            "com.example.none",
            configuration(fontScale = 1.0f),
        )

        assertEquals(null, classification)
    }

    @Test
    fun classifiesANullConfigurationSeparately() {
        assertEquals("null_config", ResourcesImplHookInstaller.classifyConfigurationReplay(PACKAGE, null))
    }

    /** A configured percentage that resolved to "off" carries no target to compare against. */
    @Test
    fun classifiesNothingWhenTheFontRouteIsDisabled() {
        ProcessRuntimeSnapshotRegistry.installFontOnly(PACKAGE, null, FontApplyMode.OFF)

        assertEquals(
            null,
            ResourcesImplHookInstaller.classifyConfigurationReplay(PACKAGE, configuration(1.0f)),
        )
    }

    private fun installFontTarget(packageName: String, percent: Int) {
        ProcessRuntimeSnapshotRegistry.installFontOnly(
            packageName,
            percent,
            FontApplyMode.SYSTEM_EMULATION,
        )
    }

    private fun configuration(fontScale: Float): Configuration =
        Configuration().apply { this.fontScale = fontScale }

    private companion object {
        const val PACKAGE = "com.tencent.mobileqq"
        const val TARGET_PERCENT = 139
    }
}
