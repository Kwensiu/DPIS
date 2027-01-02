package io.github.kwensiu.dpis.diagnostics

import android.content.ActivityNotFoundException
import android.content.ContextWrapper
import android.content.Intent
import io.github.kwensiu.dpis.R
import java.io.File
import java.nio.file.Files
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class PackageActionsTest {
    @Test
    fun queuedPreparationRejectsAReplacementAndAUriFailureLeavesOnlyThePublishedCopyReusable() {
        val directory = Files.createTempDirectory("dpis-share-queue").toFile()
        val context = object : ContextWrapper(null) {
            override fun getCacheDir() = directory
        }
        try {
            val builder = ExportBuilderFixtures.cacheBuilder(directory)
            val first = builder.buildPackage(ExportBuilderFixtures.result())
            val shared = File(directory, DiagnosticPackageCache.SHARED_DIRECTORY_NAME).apply { mkdir() }
            val flat = checkNotNull(first.zipFile).copyTo(File(shared, first.fileName))
            val bytes = flat.readBytes()
            val queue = DiagnosticPackageCache.fileOperationsExecutor
            val replacement = queue.submit<ExportBuilder.DiagnosticPackage> {
                first.deleteZipFile()
                builder.buildPackage(ExportBuilderFixtures.result())
            }
            val stale = queue.submit<String?> {
                prepareDiagnosticShare(context, first.selection) { throw AssertionError("stale source accepted") }
            }
            assertNull(stale.get(5, TimeUnit.SECONDS))
            val next = replacement.get(5, TimeUnit.SECONDS)
            assertEquals(first.fileName, next.fileName)
            assertEquals(listOf(flat), shared.listFiles()!!.toList())

            var published: File? = null
            val failed = queue.submit<Intent?> {
                prepareDiagnosticShare(context, next.selection) { file ->
                    published = file
                    throw IllegalArgumentException("URI unavailable")
                }
            }
            val messages = mutableListOf<Int>()
            val launched = deliverDiagnosticShare(failed.get(5, TimeUnit.SECONDS), { messages.add(it) }) {
                error("A failed URI cannot open a chooser")
            }
            assertFalse(launched)
            assertEquals(listOf(R.string.feedback_diagnostic_share_preparation_failed), messages)
            val copy = checkNotNull(published)
            assertArrayEquals(checkNotNull(next.zipFile).readBytes(), copy.readBytes())
            val path = queue.submit<String?> {
                prepareDiagnosticShare(context, next.selection) { it.absolutePath }
            }
            assertEquals(copy.absolutePath, path.get(5, TimeUnit.SECONDS))
            assertArrayEquals(bytes, flat.readBytes())
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun chooserLaunchFailuresKeepTheirOwnMessageAfterSuccessfulPreparation() {
        for (failure in listOf(ActivityNotFoundException(), SecurityException())) {
            val messages = mutableListOf<Int>()
            val launched = deliverDiagnosticShare(Intent(), { messages.add(it) }) { throw failure }
            assertFalse(launched)
            assertEquals(listOf(R.string.feedback_diagnostic_share_failed), messages)
        }
    }

    @Test
    fun aFailedPreparationLeavesTheClipboardAloneAndNeverReportsSuccess() {
        val failure = R.string.feedback_diagnostic_path_copy_failed
        assertEquals(failure, deliverDiagnosticPath(null, true) { error("no prepared copy") })
        assertEquals(failure, deliverDiagnosticPath("/shared/result.zip", true) { false })
        assertNull(deliverDiagnosticPath(null, false) { error("inactive page") })
    }

    @Test
    fun saveReportsTheSameOutcomeBeforeAndAfterConfigurationRecreation() {
        for (recreated in listOf(false, true)) {
            fun message(success: Boolean) = diagnosticSaveResultMessage(
                success = success,
                finishing = false,
                destroyed = recreated,
                changingConfigurations = recreated,
            )

            assertEquals(R.string.feedback_diagnostic_save_success, message(success = true))
            assertEquals(R.string.feedback_diagnostic_save_failed, message(success = false))
        }
    }

    @Test
    fun saveDoesNotNotifyAfterLeavingTheActivity() {
        for (success in listOf(false, true)) {
            fun message(finishing: Boolean, destroyed: Boolean) = diagnosticSaveResultMessage(
                success = success,
                finishing = finishing,
                destroyed = destroyed,
                changingConfigurations = false,
            )

            assertNull(message(finishing = true, destroyed = false))
            assertNull(message(finishing = false, destroyed = true))
        }
    }
}
