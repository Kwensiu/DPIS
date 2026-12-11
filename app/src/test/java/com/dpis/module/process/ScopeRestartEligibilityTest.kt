package com.dpis.module.process

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScopeRestartEligibilityTest {
    private val confirmed = ScopeRestart.Target(
        "com.example",
        "com.example/.MainActivity",
        ScopeRestart.Installation("/data/app/old/base.apk", "/data/app/old/lib/arm64", 1L),
    )
    private val scope = setOf(confirmed.packageName)

    @Test
    fun restartRequiresConfirmedScopeAndSameLauncherComponent() {
        assertTrue(ScopeRestart.targetStillEligible(confirmed, scope, emptySet(), confirmed.copy()))
        assertFalse(ScopeRestart.targetStillEligible(confirmed, emptySet(), emptySet(), confirmed))
        assertFalse(ScopeRestart.targetStillEligible(confirmed, scope, scope, confirmed))
        assertFalse(
            ScopeRestart.targetStillEligible(
                confirmed,
                scope,
                emptySet(),
                confirmed.copy(launcherComponent = "com.example/.UpdatedActivity"),
            ),
        )
        assertFalse(ScopeRestart.targetStillEligible(confirmed, scope, emptySet(), null))
    }

    @Test
    fun skipsReplacedInstallationEvenWhenLauncherComponentIsUnchanged() {
        val installation = confirmed.installation
        val replacements = listOf(
            installation.copy(apkPath = "/data/app/new/base.apk"),
            installation.copy(nativeLibraryDir = "/data/app/new/lib/arm64"),
            installation.copy(lastUpdateTime = 2L),
        )

        for (replacement in replacements) {
            val current = confirmed.copy(installation = replacement)
            assertFalse(ScopeRestart.targetStillEligible(confirmed, scope, emptySet(), current))
        }
    }
}
