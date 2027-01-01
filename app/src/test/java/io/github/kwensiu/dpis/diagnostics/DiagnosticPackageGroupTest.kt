package io.github.kwensiu.dpis.diagnostics

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Test

class DiagnosticPackageGroupTest {
    @Test
    fun groupsEntriesWithTotalsAndDeterministicDescendingOrdering() {
        val entries = listOf(
            entry("com.example.zeta", "z-large.zip", 8L),
            entry("com.example.alpha", "alpha-small.zip", 3L),
            entry("com.example.alpha", "alpha-large.zip", 7L),
            entry("com.example.zeta", "z-small.zip", 2L),
            entry("com.example.tie", "tie-z.zip", 5L),
            entry("com.example.tie", "tie-a.zip", 5L),
        )

        val groups = groupDiagnosticPackages(entries)

        assertEquals(
            listOf("com.example.alpha", "com.example.tie", "com.example.zeta"),
            groups.map { it.packageName },
        )
        assertEquals(listOf(10L, 10L, 10L), groups.map { it.totalSizeBytes })
        assertEquals(
            listOf("alpha-large.zip", "alpha-small.zip"),
            groups[0].entries.map { it.file.name },
        )
        assertEquals(
            listOf("tie-a.zip", "tie-z.zip"),
            groups[1].entries.map { it.file.name },
        )
        assertEquals(
            listOf("z-large.zip", "z-small.zip"),
            groups[2].entries.map { it.file.name },
        )
    }

    @Test
    fun ordersGroupsByTotalSizeBeforePackageNameTieBreak() {
        val groups = groupDiagnosticPackages(
            listOf(
                entry("com.example.zeta", "z.zip", 4L),
                entry("com.example.alpha", "alpha.zip", 6L),
                entry("com.example.beta", "beta.zip", 6L),
            ),
        )

        assertEquals(
            listOf("com.example.alpha", "com.example.beta", "com.example.zeta"),
            groups.map { it.packageName },
        )
    }

    @Test
    fun returnsEmptyListForEmptyInput() {
        assertEquals(emptyList<DiagnosticPackageGroup>(), groupDiagnosticPackages(emptyList()))
    }

    private fun entry(packageName: String, fileName: String, sizeBytes: Long) =
        DiagnosticPackageCache.Entry(
            file = File(fileName),
            packageName = packageName,
            lastModified = 0L,
            sizeBytes = sizeBytes,
            recordingDate = null,
            durationSeconds = null,
            version = "test",
        )
}
