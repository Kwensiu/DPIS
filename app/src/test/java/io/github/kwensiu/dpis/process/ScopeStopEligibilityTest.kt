package io.github.kwensiu.dpis.process

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScopeStopEligibilityTest {
    private val modulePackageName = "io.github.kwensiu.dpis.debug"
    private val confirmedPackageName = "com.example"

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
            setOf("com.android.systemui", confirmedPackageName, modulePackageName, "com.android.settings", "android"),
        )

        assertEquals(
            listOf(confirmedPackageName, "com.android.settings", "com.android.systemui"),
            selection.candidates(modulePackageName).toList(),
        )
    }

    @Test
    fun batchedStatusesKeepEachTargetOutcome() {
        val statuses = ScopeStop.parseBatchStatuses(
            """
            DPIS_SCOPE_STOP_RESULT 0 1
            DPIS_SCOPE_STOP_RESULT 1 0
            DPIS_SCOPE_STOP_RESULT 2 timeout
            """.trimIndent(),
        )

        assertEquals(mapOf(0 to "1", 1 to "0", 2 to "timeout"), statuses)
    }

    @Test
    fun batchedAggregationContinuesAfterFailure() {
        val result = ScopeStop.aggregateBatchResult(
            total = 4,
            preFailed = setOf(3),
            statuses = mapOf(0 to "timeout", 1 to "0", 2 to "0"),
            requiresRoot = false,
        )

        assertEquals(4, result.total)
        assertEquals(2, result.stopped)
        assertEquals(2, result.failed)
        assertFalse(result.requiresRoot)
    }

    @Test
    fun missingBatchStatusesAreFailuresAndRootRequirementIsPreserved() {
        val result = ScopeStop.aggregateBatchResult(
            total = 3,
            preFailed = emptySet(),
            statuses = mapOf(0 to "0"),
            requiresRoot = true,
        )

        assertEquals(1, result.stopped)
        assertEquals(2, result.failed)
        assertTrue(result.requiresRoot)
    }

    @Test
    fun completedStatusesSurviveOuterTimeoutError() {
        val result = ScopeStop.aggregateBatchResult(
            total = 3,
            preFailed = emptySet(),
            statuses = mapOf(0 to "0", 1 to "1"),
            requiresRoot = false,
            error = "command timed out",
        )

        assertEquals(1, result.stopped)
        assertEquals(2, result.failed)
        assertEquals("command timed out", result.error)
    }
}
