package io.github.kwensiu.dpis.updates.ui

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdatePackageInstallerTest {
    @Test
    fun failedApkDeletionReportsFailureButStillClearsOtherUpdatesAndAllowsRetry() {
        val directory = Files.createTempDirectory("dpis-updates").toFile()
        try {
            val blocked = directory.resolve("blocked.apk").apply { writeText("keep") }
            val other = directory.resolve("other.apk").apply { writeText("remove") }
            val cache = object : File(directory.path) {
                override fun listFiles() = arrayOf(
                    object : File(blocked.path) {
                        override fun delete() = false
                    },
                    other,
                )
            }
            assertFalse(UpdatePackageInstaller.deleteUpdateFiles(cache))
            assertTrue(blocked.exists())
            assertFalse(other.exists())
            assertTrue(UpdatePackageInstaller.deleteUpdateFiles(directory))
            assertFalse(directory.exists())
            assertTrue(UpdatePackageInstaller.deleteUpdateFiles(directory))
        } finally {
            directory.deleteRecursively()
        }
    }
}
