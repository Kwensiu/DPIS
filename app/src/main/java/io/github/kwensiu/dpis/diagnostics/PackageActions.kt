package io.github.kwensiu.dpis.diagnostics

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.core.content.FileProvider
import io.github.kwensiu.dpis.R
import java.io.File
import java.io.IOException
import java.util.concurrent.ExecutorService

/** Owns the user-facing file actions for an already-created diagnostic package. */
class PackageActions(
    private val activity: Activity,
    private val executor: ExecutorService,
    private val launchActivityForResult: (Intent) -> Unit,
) {
    internal fun launchSaveCachedDiagnosticPackage(selection: DiagnosticPackageCache.Selection): Boolean {
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType(ExportBuilder.MIME_TYPE)
            .putExtra(Intent.EXTRA_TITLE, selection.fileName)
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

    internal fun saveCachedDiagnosticPackage(
        uri: Uri?,
        selection: DiagnosticPackageCache.Selection?,
        onComplete: () -> Unit = {},
    ) {
        if (uri == null || selection == null) {
            showToast(R.string.feedback_diagnostic_save_failed)
            onComplete()
            return
        }
        val context = activity.applicationContext
        val resources = activity.resources
        DiagnosticPackageCache().save(
            context.cacheDir,
            selection,
            openDestination = { context.contentResolver.openOutputStream(uri) },
        ) { success ->
            activity.runOnUiThread {
                val message = diagnosticSaveResultMessage(
                    success = success,
                    finishing = activity.isFinishing,
                    destroyed = activity.isDestroyed,
                    changingConfigurations = activity.isChangingConfigurations,
                )
                if (message != null) {
                    // Keep the app language without using the old Activity as the toast context.
                    Toast.makeText(context, resources.getText(message), Toast.LENGTH_SHORT).show()
                }
                onComplete()
            }
        }
    }

    internal fun prepareCachedDiagnosticShare(
        selection: DiagnosticPackageCache.Selection,
        onPrepared: (Intent?) -> Unit,
    ) {
        val context = activity.applicationContext
        prepareSharedCopy(selection, onPrepared) { file ->
            val uri = FileProvider.getUriForFile(context, context.packageName + ".fileprovider", file)
            Intent(Intent.ACTION_SEND)
                .setType(ExportBuilder.MIME_TYPE)
                .putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    private fun <T> prepareSharedCopy(
        selection: DiagnosticPackageCache.Selection,
        onPrepared: (T?) -> Unit,
        result: (File) -> T,
    ) {
        val context = activity.applicationContext
        val main = Handler(Looper.getMainLooper())
        executor.execute {
            val prepared = prepareDiagnosticShare(context, selection, result)
            main.post { onPrepared(prepared) }
        }
    }

    internal fun copyFeedbackDiagnosticPath(
        selection: DiagnosticPackageCache.Selection,
        isCurrent: () -> Boolean,
    ) {
        prepareSharedCopy(
            selection,
            onPrepared = { path ->
                deliverDiagnosticPath(path, isCurrent(), ::copyToClipboard)?.let(::showToast)
            },
            result = { it.absolutePath },
        )
    }

    private fun copyToClipboard(path: String): Boolean {
        return try {
            val clipboard = activity.getSystemService(ClipboardManager::class.java) ?: return false
            clipboard.setPrimaryClip(ClipData.newPlainText(activity.getString(R.string.feedback_diagnostic_action), path))
            true
        } catch (failure: RuntimeException) {
            DpisLog.e("diagnostic path copy failed", failure)
            false
        }
    }

    internal fun launchPreparedShare(intent: Intent?, launchChooser: (Intent) -> Unit): Boolean =
        deliverDiagnosticShare(intent, ::showToast) { prepared ->
            launchChooser(Intent.createChooser(prepared, activity.getString(R.string.feedback_diagnostic_share_action)))
        }

    private fun showToast(messageResId: Int) {
        Toast.makeText(activity, messageResId, Toast.LENGTH_SHORT).show()
    }
}

internal fun <T> prepareDiagnosticShare(
    context: Context,
    selection: DiagnosticPackageCache.Selection,
    result: (File) -> T,
): T? = try {
    DiagnosticPackageCache().prepareSharedCopy(context.cacheDir, selection)?.let(result)
} catch (failure: IOException) {
    DpisLog.e("diagnostic share copy failed", failure)
    null
} catch (failure: RuntimeException) {
    DpisLog.e("diagnostic share preparation failed", failure)
    null
}

internal fun deliverDiagnosticShare(
    intent: Intent?,
    showFailure: (Int) -> Unit,
    launch: (Intent) -> Unit,
): Boolean {
    if (intent == null) {
        showFailure(R.string.feedback_diagnostic_share_preparation_failed)
        return false
    }
    return try {
        launch(intent)
        true
    } catch (_: ActivityNotFoundException) {
        showFailure(R.string.feedback_diagnostic_share_failed)
        false
    } catch (_: SecurityException) {
        showFailure(R.string.feedback_diagnostic_share_failed)
        false
    }
}

internal fun deliverDiagnosticPath(path: String?, isCurrent: Boolean, copyToClipboard: (String) -> Boolean): Int? {
    if (!isCurrent) return null
    return if (path != null && copyToClipboard(path)) {
        R.string.feedback_diagnostic_path_copied
    } else {
        R.string.feedback_diagnostic_path_copy_failed
    }
}

internal fun diagnosticSaveResultMessage(
    success: Boolean,
    finishing: Boolean,
    destroyed: Boolean,
    changingConfigurations: Boolean,
): Int? = when {
    finishing || (destroyed && !changingConfigurations) -> null
    success -> R.string.feedback_diagnostic_save_success
    else -> R.string.feedback_diagnostic_save_failed
}
