package io.github.kwensiu.dpis.diagnostics

import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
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
    fun historyUsesLocalRecordingDaysAndLeavesSizeOrderAvailable() {
        val beforeMidnight = Instant.parse("2026-12-31T15:59:59Z").toEpochMilli()
        val midnight = beforeMidnight + 1_000
        val large = entry("app", "large.zip", 90).copy(recordingDate = beforeMidnight)
        val first = entry("app", "first.zip", 30).copy(recordingDate = midnight)
        val latest = entry("app", "latest.zip", 10).copy(recordingDate = midnight + 1_000)
        val group = groupDiagnosticPackages(listOf(first, large, latest)).single()

        val days = group.recordingsByDay(ZoneId.of("Asia/Shanghai"))

        assertEquals(listOf(LocalDate.of(2027, 1, 1), LocalDate.of(2026, 12, 31)), days.keys.toList())
        assertEquals(listOf(listOf(latest, first), listOf(large)), days.values.toList())
        assertEquals(listOf(large, first, latest), group.entries)
    }

    @Test
    fun historyKeepsTiedRecordingsAndPutsMissingDatesLastRegardlessOfFileModification() {
        val unknown = entry("app", "legacy.zip", 90).copy(lastModified = 10_000)
        val a = entry("app", "a.zip", 10).copy(recordingDate = 1_000)
        val b = entry("app", "b.zip", 30).copy(recordingDate = 1_000)
        val group = groupDiagnosticPackages(listOf(unknown, b, a)).single()

        val days = group.recordingsByDay(ZoneId.of("UTC"))

        assertEquals(listOf(LocalDate.of(1970, 1, 1), null), days.keys.toList())
        assertEquals(listOf(listOf(a, b), listOf(unknown)), days.values.toList())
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
