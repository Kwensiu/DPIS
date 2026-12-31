package io.github.kwensiu.dpis.diagnostics

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.core.content.FileProvider
import io.github.kwensiu.dpis.R
import io.github.kwensiu.dpis.diagnostics.DiagnosticPackageCache.Companion.SHARED_DIRECTORY_NAME
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.ExecutorService

/** Owns the user-facing file actions for an already-created diagnostic package. */
class PackageActions(
    private val activity: Activity,
    private val executor: ExecutorService,
    private val launchActivityForResult: (Intent) -> Unit,
) {
    internal fun launchSaveCachedDiagnosticPackage(fileName: String): Boolean {
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType(ExportBuilder.MIME_TYPE)
            .putExtra(Intent.EXTRA_TITLE, fileName)
        return try {
            launchActivityForResult(intent)
            true
        } catch (_: ActivityNotFoundException) {
            showToast(R.string.feedback_diagnostic_save_failed)
            false
        } catch (_: SecurityException) {
            showToast(R.string.feedback_diagnostic_save_failed)
            false
        }
    }

    fun launchSaveFeedbackDiagnosticPicker(diagnosticPackage: ExportBuilder.DiagnosticPackage?) {
        if (diagnosticPackage != null) {
            launchSaveCachedDiagnosticPackage(diagnosticPackage.fileName)
        }
    }

    internal fun saveCachedDiagnosticPackage(uri: Uri?, fileName: String?, onComplete: () -> Unit) {
        saveDiagnosticZip(uri, onComplete) {
            fileName?.let { DiagnosticPackageCache().find(activity.cacheDir, it)?.file }
        }
    }

    fun saveFeedbackDiagnosticZip(uri: Uri?, diagnosticPackage: ExportBuilder.DiagnosticPackage?) {
        if (diagnosticPackage == null) {
            showToast(R.string.feedback_diagnostic_save_failed)
            return
        }
        saveDiagnosticZip(uri) { diagnosticPackage.zipFile }
    }

    private fun saveDiagnosticZip(
        uri: Uri?,
        onComplete: (() -> Unit)? = null,
        sourceFile: () -> File?,
    ) {
        if (uri == null) {
            showToast(R.string.feedback_diagnostic_save_failed)
            onComplete?.invoke()
            return
        }
        executor.execute {
            val success = try {
                DiagnosticPackageCache.withFileOperations {
                    val source = sourceFile() ?: throw IOException("Diagnostic ZIP file is unavailable")
                    source.inputStream().use { input ->
                        val output = activity.contentResolver.openOutputStream(uri)
                            ?: throw IOException("Unable to open diagnostic output")
                        output.use { input.copyTo(it) }
                    }
                }
                true
            } catch (_: IOException) {
                false
            } catch (_: RuntimeException) {
                false
            }
            activity.runOnUiThread {
                if (onComplete == null || (!activity.isDestroyed && !activity.isFinishing)) {
                    showToast(
                        if (success) {
                            R.string.feedback_diagnostic_save_success
                        } else {
                            R.string.feedback_diagnostic_save_failed
                        },
                    )
                }
                onComplete?.invoke()
            }
        }
    }

    internal fun shareCachedDiagnosticPackage(
        fileName: String,
        launchChooser: (Intent) -> Unit,
        onComplete: (Boolean) -> Unit,
    ) {
        shareDiagnosticZip(fileName, launchChooser, onComplete) {
            DiagnosticPackageCache().find(activity.cacheDir, fileName)?.file
        }
    }

    fun shareFeedbackDiagnostic(diagnosticPackage: ExportBuilder.DiagnosticPackage?) {
        if (diagnosticPackage != null) {
            shareDiagnosticZip(diagnosticPackage.fileName) { diagnosticPackage.zipFile }
        }
    }

    private fun shareDiagnosticZip(
        fileName: String,
        launchChooser: (Intent) -> Unit = { activity.startActivity(it) },
        onComplete: ((Boolean) -> Unit)? = null,
        sourceFile: () -> File?,
    ) {
        executor.execute {
            val uri = try {
                DiagnosticPackageCache.withFileOperations {
                    val source = sourceFile() ?: throw IOException("Diagnostic ZIP file is unavailable")
                    val file = writeSharedFeedbackDiagnosticZip(fileName, source)
                    FileProvider.getUriForFile(activity, activity.packageName + ".fileprovider", file)
                }
            } catch (_: IOException) {
                null
            } catch (_: RuntimeException) {
                null
            }
            activity.runOnUiThread {
                val chooserLaunched = when {
                    onComplete != null && (activity.isDestroyed || activity.isFinishing) -> false
                    uri == null -> {
                        showToast(R.string.feedback_diagnostic_share_failed)
                        false
                    }
                    else -> launchFeedbackDiagnosticShareSheet(uri, launchChooser)
                }
                onComplete?.invoke(chooserLaunched)
            }
        }
    }

    fun feedbackDiagnosticSharedCachePath(
        diagnosticPackage: ExportBuilder.DiagnosticPackage,
    ): String = File(
        activity.cacheDir,
        "$SHARED_DIRECTORY_NAME/${diagnosticPackage.fileName}",
    ).absolutePath

    fun copyFeedbackDiagnosticPath(path: String?) {
        if (path.isNullOrBlank()) {
            return
        }
        val clipboard = activity.getSystemService(ClipboardManager::class.java) ?: return
        clipboard.setPrimaryClip(
            ClipData.newPlainText(
                activity.getString(R.string.feedback_diagnostic_action),
                path,
            ),
        )
        showToast(R.string.feedback_diagnostic_path_copied)
    }

    private fun writeSharedFeedbackDiagnosticZip(fileName: String, source: File): File {
        val directory = File(activity.cacheDir, SHARED_DIRECTORY_NAME)
        if (!directory.isDirectory && !directory.mkdirs()) {
            throw IOException("Unable to create diagnostic share directory")
        }
        val file = File(directory, fileName)
        val temporary = File.createTempFile("diagnostic-share-", ".tmp", directory)
        try {
            source.inputStream().use { input ->
                temporary.outputStream().use { input.copyTo(it) }
            }
            Files.move(temporary.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
        } finally {
            temporary.delete()
        }
        return file
    }

    private fun launchFeedbackDiagnosticShareSheet(uri: Uri, launchChooser: (Intent) -> Unit): Boolean {
        val intent = Intent(Intent.ACTION_SEND)
            .setType(ExportBuilder.MIME_TYPE)
            .putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        return try {
            launchChooser(Intent.createChooser(intent, activity.getString(R.string.feedback_diagnostic_share_action)))
            true
        } catch (_: ActivityNotFoundException) {
            showToast(R.string.feedback_diagnostic_share_failed)
            false
        } catch (_: SecurityException) {
            showToast(R.string.feedback_diagnostic_share_failed)
            false
        }
    }

    private fun showToast(messageResId: Int) {
        Toast.makeText(activity, messageResId, Toast.LENGTH_SHORT).show()
    }
}
