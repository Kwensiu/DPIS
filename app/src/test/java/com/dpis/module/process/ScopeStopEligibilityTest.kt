package com.dpis.module.process

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScopeStopEligibilityTest {
    private val modulePackageName = "com.dpis.module.debug"
    private val confirmed = ScopeStop.Target(
        "com.example",
        10123,
        ScopeStop.Installation("/data/app/old/base.apk", "/data/app/old/lib/arm64", 1L),
    )

    @Test
    fun includesSystemUiWhenItIsTheOnlySelectedApp() {
        val selection = ScopeStop.ScopeSelection(setOf("com.android.systemui"))

        assertEquals(listOf("com.android.systemui"), selection.candidates(modulePackageName).toList())
    }

    @Test
    fun skipsFrameworkAndModuleAndProcessesSystemUiLast() {
        val selection = ScopeStop.ScopeSelection(
            setOf("com.android.systemui", confirmed.packageName, modulePackageName, "com.android.settings", "android"),
        )

        assertEquals(
            listOf(confirmed.packageName, "com.android.settings", "com.android.systemui"),
            selection.candidates(modulePackageName).toList(),
        )
    }

    @Test
    fun forceStopRequiresSameTargetUid() {
        assertTrue(ScopeStop.targetStillEligible(confirmed, confirmed.copy()))
        assertFalse(
            ScopeStop.targetStillEligible(
                confirmed,
                confirmed.copy(uid = 10124),
            ),
        )
        assertFalse(ScopeStop.targetStillEligible(confirmed, null))
    }

    @Test
    fun skipsReplacedInstallationEvenWhenPackageAndUidAreUnchanged() {
        val installation = confirmed.installation
        val replacements = listOf(
            installation.copy(apkPath = "/data/app/new/base.apk"),
            installation.copy(nativeLibraryDir = "/data/app/new/lib/arm64"),
            installation.copy(lastUpdateTime = 2L),
        )

        for (replacement in replacements) {
            val current = confirmed.copy(installation = replacement)
            assertFalse(ScopeStop.targetStillEligible(confirmed, current))
        }
    }
}
