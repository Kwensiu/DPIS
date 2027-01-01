package io.github.kwensiu.dpis.diagnostics

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** A diagnostic package and its cached files, ordered by size within the package. */
data class DiagnosticPackageGroup(
    val packageName: String,
    val entries: List<DiagnosticPackageCache.Entry>,
    val totalSizeBytes: Long,
)

/** Local recording days, newest first. A file's modification time is not a recording timestamp. */
internal fun DiagnosticPackageGroup.recordingsByDay(
    zone: ZoneId,
): Map<LocalDate?, List<DiagnosticPackageCache.Entry>> =
    entries.sortedWith(
        compareByDescending<DiagnosticPackageCache.Entry> { it.recordingDate }
            .thenBy { it.file.name },
    ).groupBy { entry ->
        entry.recordingDate?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalDate() }
    }

/** Groups cached diagnostic files by package and orders groups and entries deterministically. */
fun groupDiagnosticPackages(entries: List<DiagnosticPackageCache.Entry>): List<DiagnosticPackageGroup> =
    entries
        .groupBy { it.packageName }
        .map { (packageName, packageEntries) ->
            val sortedEntries = packageEntries.sortedWith(
                compareByDescending<DiagnosticPackageCache.Entry> { it.sizeBytes }
                    .thenBy { it.file.name },
            )
            DiagnosticPackageGroup(
                packageName = packageName,
                entries = sortedEntries,
                totalSizeBytes = sortedEntries.sumOf { it.sizeBytes },
            )
        }
        .sortedWith(
            compareByDescending<DiagnosticPackageGroup> { it.totalSizeBytes }
                .thenBy { it.packageName },
        )
