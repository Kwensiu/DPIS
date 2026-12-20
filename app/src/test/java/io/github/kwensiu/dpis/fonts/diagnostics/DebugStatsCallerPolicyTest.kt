package io.github.kwensiu.dpis.fonts.diagnostics

import io.github.kwensiu.dpis.fonts.diagnostics.DebugStatsCallerPolicy
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DebugStatsCallerPolicyTest {
    @Test
    fun acceptsStatsOnlyFromAConfiguredPackageOwnedByTheCallingUid() {
        assertTrue(
            DebugStatsCallerPolicy.isAuthorized(
                sourcePackage = "com.example.target",
                packagesForUid = setOf("com.example.target"),
                configuredPackages = setOf("com.example.target"),
            ),
        )
    }

    @Test
    fun rejectsAnUnconfiguredPackageEvenWhenItOwnsTheCallingUid() {
        assertFalse(
            DebugStatsCallerPolicy.isAuthorized(
                sourcePackage = "com.example.other",
                packagesForUid = setOf("com.example.other"),
                configuredPackages = setOf("com.example.target"),
            ),
        )
    }

    @Test
    fun rejectsAConfiguredPackageNotOwnedByTheCallingUid() {
        assertFalse(
            DebugStatsCallerPolicy.isAuthorized(
                sourcePackage = "com.example.target",
                packagesForUid = setOf("com.example.other"),
                configuredPackages = setOf("com.example.target"),
            ),
        )
    }
}
