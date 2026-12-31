package io.github.kwensiu.dpis.settings.ui

import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.kwensiu.dpis.R
import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.diagnostics.DiagnosticPackageCache
import io.github.kwensiu.dpis.diagnostics.PackageActions
import io.github.kwensiu.dpis.settings.SafeCacheCleaner

internal data class CacheManagementState(
    val snapshot: CacheSnapshot = CacheSnapshot(),
    val loading: Boolean = true,
    val loadFailed: Boolean = false,
    val cleaning: Boolean = false,
    val fileOperationRunning: Boolean = false,
    val retentionDays: Int? = null,
    val pendingSaveFileName: String? = null,
    val shareChooserPending: Boolean = false,
) {
    val fileActionsEnabled: Boolean
        get() = !loading && !fileOperationRunning && pendingSaveFileName == null && !shareChooserPending
}

internal data class CacheSnapshot(
    val entries: List<DiagnosticPackageCache.Entry> = emptyList(),
    val appLabels: Map<String, String> = emptyMap(),
    val usage: String = "",
)

internal class CacheManagementSession(
    private val activity: Activity,
    createConfigStore: () -> DpisConfigStore,
    launchSavePicker: (Intent) -> Unit,
    private val launchShareChooser: (Intent) -> Unit,
    pendingSaveFileName: String?,
    shareChooserPending: Boolean,
) {
    private val context = activity.applicationContext
    private val cache = DiagnosticPackageCache()
    private val config by lazy(createConfigStore)
    private val executor = DiagnosticPackageCache.fileOperationsExecutor
    private val packageActions = PackageActions(activity, executor, launchSavePicker)
    private var savedRetentionDays = DiagnosticPackageCache.DEFAULT_RETENTION_DAYS
    private var pendingRetentionWrites = 0

    var state by mutableStateOf(
        CacheManagementState(
            pendingSaveFileName = pendingSaveFileName,
            shareChooserPending = shareChooserPending,
        ),
    )
        private set

    init {
        executor.execute {
            val days = runCatching { config.diagnosticCacheRetentionDays }
                .getOrDefault(DiagnosticPackageCache.DEFAULT_RETENTION_DAYS)
            updateUi {
                savedRetentionDays = days
                state = state.copy(retentionDays = days)
            }
        }
    }

    fun refresh() = queueSnapshot()

    fun saveRetentionDays(days: Int) {
        if (state.retentionDays == null || state.retentionDays == days) return
        state = state.copy(retentionDays = days)
        pendingRetentionWrites++
        // Accepted writes stay queued ahead of a replacement session's initial read.
        executor.execute {
            val saved = runCatching { config.setDiagnosticCacheRetentionDays(days) }.getOrDefault(false)
            updateUi {
                pendingRetentionWrites--
                if (saved) {
                    savedRetentionDays = days
                } else {
                    showToast(R.string.cache_management_retention_save_failed)
                }
                if (pendingRetentionWrites == 0) state = state.copy(retentionDays = savedRetentionDays)
            }
        }
    }

    fun launchSave(entry: DiagnosticPackageCache.Entry) {
        if (!state.fileActionsEnabled) return
        val fileName = entry.file.name
        state = state.copy(pendingSaveFileName = fileName)
        if (!packageActions.launchSaveCachedDiagnosticPackage(fileName)) {
            state = state.copy(pendingSaveFileName = null)
        }
    }

    fun onSaveResult(accepted: Boolean, uri: Uri?) {
        val fileName = state.pendingSaveFileName
        state = state.copy(pendingSaveFileName = null, fileOperationRunning = accepted || state.fileOperationRunning)
        if (accepted) {
            packageActions.saveCachedDiagnosticPackage(uri, fileName) {
                updateUi { queueSnapshot(finishFileOperation = true) }
            }
        }
    }

    fun sharePackage(entry: DiagnosticPackageCache.Entry) {
        if (!state.fileActionsEnabled) return
        state = state.copy(fileOperationRunning = true)
        packageActions.shareCachedDiagnosticPackage(
            fileName = entry.file.name,
            launchChooser = {
                state = state.copy(shareChooserPending = true)
                launchShareChooser(it)
            },
        ) { chooserLaunched ->
            updateUi {
                if (!chooserLaunched) state = state.copy(shareChooserPending = false)
                queueSnapshot(finishFileOperation = true)
            }
        }
    }

    fun onShareResult() {
        state = state.copy(shareChooserPending = false)
    }

    fun clearCache() = changeCache(R.string.cache_management_clear_failed, cleaning = true) {
        DiagnosticPackageCache.withFileOperations {
            SafeCacheCleaner.clearAll(context)
            if (SafeCacheCleaner.hasLegacyPublicFontDebugCache()) {
                R.string.settings_clear_cache_legacy_public_file_blocked
            } else {
                R.string.settings_clear_cache_done
            }
        }
    }

    fun deletePackage(entry: DiagnosticPackageCache.Entry) = changeCache(R.string.cache_management_delete_failed) {
        if (cache.delete(context.cacheDir, entry.file.name)) null else R.string.cache_management_delete_failed
    }

    private fun changeCache(failureMessage: Int, cleaning: Boolean = false, change: () -> Int?) {
        if (!state.fileActionsEnabled) return
        state = state.copy(fileOperationRunning = true, cleaning = cleaning)
        queueSnapshot(finishFileOperation = true) { runCatching(change).getOrElse { failureMessage } }
    }

    private fun queueSnapshot(
        finishFileOperation: Boolean = false,
        change: () -> Int? = { null },
    ) {
        executor.execute {
            val message = change()
            val snapshot = runCatching(::readSnapshot)
            updateUi {
                state = state.copy(
                    snapshot = snapshot.getOrDefault(state.snapshot),
                    loading = false,
                    loadFailed = snapshot.isFailure,
                    cleaning = state.cleaning && !finishFileOperation,
                    fileOperationRunning = state.fileOperationRunning && !finishFileOperation,
                )
                message?.let(::showToast)
            }
        }
    }

    private fun readSnapshot(): CacheSnapshot {
        val (entries, usage) = DiagnosticPackageCache.withFileOperations {
            cache.list(context.cacheDir) to SafeCacheCleaner.formatCacheUsage(context)
        }
        return CacheSnapshot(entries, resolveAppLabels(entries), usage)
    }

    private fun resolveAppLabels(entries: List<DiagnosticPackageCache.Entry>): Map<String, String> {
        val packageManager = context.packageManager
        return buildMap {
            for (packageName in entries.map { it.packageName }.toSet()) {
                val label = try {
                    packageManager.getApplicationInfo(packageName, 0).loadLabel(packageManager).toString()
                } catch (_: PackageManager.NameNotFoundException) {
                    continue
                } catch (_: SecurityException) {
                    continue
                }
                if (label.isNotBlank() && label != packageName) put(packageName, label)
            }
        }
    }

    private fun updateUi(update: () -> Unit) {
        activity.runOnUiThread {
            if (!activity.isDestroyed && !activity.isFinishing) update()
        }
    }

    private fun showToast(message: Int) {
        Toast.makeText(activity, message, Toast.LENGTH_SHORT).show()
    }
}
