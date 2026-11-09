package com.dpis.module.runtime.font

import com.dpis.module.hooks.ProcessRuntimeSnapshotRegistry
import com.dpis.module.FakePrefs
import com.dpis.module.config.DpisConfigStore
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProcessRuntimeSnapshotFontTest {
    private val packageName = "com.example.font.snapshot"

    @After
    fun tearDown() {
        ProcessRuntimeSnapshotRegistry.clearForTest()
    }

    @Test
    fun resourcesResolutionUsesProcessSnapshotAfterStoreChanges() {
        val store = DpisConfigStore(FakePrefs()).also {
            it.setTargetFontScalePercent(packageName, 150)
            it.setTargetFontApplyMode(packageName, "field_rewrite")
        }
        ProcessRuntimeSnapshotRegistry.installFontOnly(packageName, 110, "system_emulation")

        store.setTargetFontScalePercent(packageName, 150)
        store.setTargetFontApplyMode(packageName, "field_rewrite")

        val result = FontScaleOverride.resolveForResources(
            null,
            store,
            packageName,
            1.0f,
        )

        assertEquals(1.1f, result.effective, 0.0001f)
        assertEquals(110, result.targetPercent)
        assertTrue(result.changed)
    }

    @Test
    fun disabledSnapshotLeavesIncomingFontScaleUntouched() {
        val store = DpisConfigStore(FakePrefs()).also {
            it.setTargetFontScalePercent(packageName, 150)
            it.setTargetFontApplyMode(packageName, "system_emulation")
        }
        ProcessRuntimeSnapshotRegistry.installFontOnly(packageName, 150, "off")

        val result = FontScaleOverride.resolveForResources(
            null,
            store,
            packageName,
            1.1f,
        )

        assertEquals(1.1f, result.effective, 0.0001f)
        assertFalse(result.changed)
        assertEquals(0f, FontScaleOverride.targetFactorForResources(store, packageName), 0.0001f)
        assertEquals(
            0f,
            ProcessRuntimeSnapshotRegistry.forPackage(packageName)!!.font.targetFactor,
            0.0001f,
        )
    }
}
