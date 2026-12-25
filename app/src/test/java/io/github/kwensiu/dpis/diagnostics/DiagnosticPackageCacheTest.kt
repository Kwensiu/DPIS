package io.github.kwensiu.dpis.diagnostics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class DiagnosticPackageCacheTest {
    @Test
    fun listsValidPackagesNewestFirstAndIgnoresInvalidFiles() {
        val directory = Files.createTempDirectory("diagnostic-cache-").toFile()
        try {
            val older = File(
                directory,
                "dpis-diagnostic-com.example-my_app-20231201-010203-20231201-010204.zip",
            ).apply { writeText("older") }
            val newer = File(
                directory,
                "dpis-diagnostic-org.example-tool-20231202-010203-20231202-010204.zip",
            ).apply { writeText("newer-content") }
            val duplicateTimestamp = File(
                directory,
                "dpis-diagnostic-org.example-tool-20231202-010203-20231202-010204-1.zip",
            ).apply { writeText("retained duplicate") }
            File(directory, "unrelated.zip").writeText("ignored")
            File(directory, "dpis-diagnostic-com.example-20231201-010203.zip").writeText("ignored")
            File(directory, "dpis-diagnostic-com.example-invalid-2023-01-01-20231201-010203.zip")
                .writeText("ignored")
            File(directory, "dpis-diagnostic-com.example-20231201-010203-20231201-010204.zip.tmp")
                .writeText("ignored")
            File(directory, "dpis-diagnostic-dir-20231201-010203-20231201-010204.zip")
                .mkdir()

            older.setLastModified(1_000L)
            newer.setLastModified(2_000L)
            duplicateTimestamp.setLastModified(3_000L)

            val entries = DiagnosticPackageCache().list(directory)

            assertEquals(listOf(duplicateTimestamp, newer, older), entries.map { it.file })
            assertEquals(
                listOf("org.example-tool", "org.example-tool", "com.example-my_app"),
                entries.map { it.packageName },
            )
            assertEquals(listOf(3_000L, 2_000L, 1_000L), entries.map { it.lastModified })
            assertEquals(
                listOf(duplicateTimestamp.length(), newer.length(), older.length()),
                entries.map { it.sizeBytes },
            )
        } finally {
            directory.deleteRecursively()
        }
    }
}
