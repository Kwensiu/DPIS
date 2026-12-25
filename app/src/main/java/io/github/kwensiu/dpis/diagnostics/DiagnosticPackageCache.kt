package io.github.kwensiu.dpis.diagnostics

import java.io.File

class DiagnosticPackageCache {
    data class Entry(
        val file: File,
        val packageName: String,
        val lastModified: Long,
        val sizeBytes: Long,
    )

    fun list(cacheDirectory: File): List<Entry> {
        val files = cacheDirectory.listFiles() ?: return emptyList()
        return files.mapNotNull { file ->
            if (!file.isFile) return@mapNotNull null
            val match = FILE_NAME.matchEntire(file.name) ?: return@mapNotNull null
            Entry(file, match.groupValues[1], file.lastModified(), file.length())
        }.sortedByDescending { it.lastModified }
    }

    companion object {
        private val FILE_NAME = Regex(
            "^dpis-diagnostic-(.+)-(\\d{8}-\\d{6})-(\\d{8}-\\d{6})(?:-\\d+)?\\.zip$",
        )
    }
}
