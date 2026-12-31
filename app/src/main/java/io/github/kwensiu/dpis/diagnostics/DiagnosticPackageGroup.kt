package io.github.kwensiu.dpis.diagnostics

/** A diagnostic package and its cached files, ordered by size within the package. */
data class DiagnosticPackageGroup(
    val packageName: String,
    val entries: List<DiagnosticPackageCache.Entry>,
    val totalSizeBytes: Long,
)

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
