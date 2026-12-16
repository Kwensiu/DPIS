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

    // Only well-formed service package names may become stop candidates.
    @Test
    fun readScopeFiltersInvalidPackageNames() {
        val selection = ScopeStop.readScope(
            loadScope = { listOf("com.example.app", "not a package", "", "android") },
            unavailableMessage = "Scope unavailable",
        )

        assertEquals(listOf("com.example.app"), selection.candidates(modulePackageName).toList())
    }

    // A failed framework scope read must produce an unavailable result with no stop candidates.
    @Test
    fun readScopeFailureReturnsUnavailableSelection() {
        val selection = ScopeStop.readScope(
            loadScope = { throw IllegalStateException("service died") },
            unavailableMessage = "Scope unavailable",
        )

        assertEquals("Scope unavailable", selection.error)
        assertTrue(selection.candidates(modulePackageName).none())
    }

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
