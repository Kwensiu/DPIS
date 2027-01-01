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
import io.github.kwensiu.dpis.diagnostics.DpisLog
import io.github.kwensiu.dpis.diagnostics.PackageActions
import io.github.kwensiu.dpis.settings.SafeCacheCleaner

internal data class CacheManagementState(
    val snapshot: CacheSnapshot = CacheSnapshot(),
    val loading: Boolean = true,
    val loadFailed: Boolean = false,
    val cleaning: Boolean = false,
    val fileOperationRunning: Boolean = false,
    val retentionDays: Int? = null,
    val pendingSave: DiagnosticPackageCache.Selection? = null,
    val shareChooserPending: Boolean = false,
) {
    val fileActionsEnabled: Boolean
        get() = !loading && !fileOperationRunning && pendingSave == null && !shareChooserPending
}

internal data class CacheSnapshot(
    val entries: List<DiagnosticPackageCache.Entry> = emptyList(),
    val appLabels: Map<String, String> = emptyMap(),
    val usageBytes: Long? = null,
)

internal class CacheManagementSession(
    private val activity: Activity,
    createConfigStore: () -> DpisConfigStore,
    launchSavePicker: (Intent) -> Unit,
    private val launchShareChooser: (Intent) -> Unit,
    private val share: CacheShareViewModel,
    pendingSave: DiagnosticPackageCache.Selection?,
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
            fileOperationRunning = share.pending,
            pendingSave = pendingSave,
            shareChooserPending = shareChooserPending,
        ),
    )
        private set

    init {
        executor.execute {
            val days = cacheOperation("read retention") { config.diagnosticCacheRetentionDays }
                .getOrDefault(DiagnosticPackageCache.DEFAULT_RETENTION_DAYS)
            updateUi {
                savedRetentionDays = days
                state = state.copy(retentionDays = days)
            }
        }
    }

    fun onResume() {
        if (!share.pending) queueSnapshot()
        share.resume { intent ->
            if (!activity.isFinishing && !activity.isDestroyed) {
                val launched = packageActions.launchPreparedShare(intent, launchShareChooser)
                state = state.copy(shareChooserPending = launched)
                queueSnapshot(finishFileOperation = true)
            }
        }
    }

    fun onPause() = share.pause()

    fun saveRetentionDays(days: Int) {
        if (state.retentionDays == null || state.retentionDays == days) return
        state = state.copy(retentionDays = days)
        pendingRetentionWrites++
        // Accepted writes stay queued ahead of a replacement session's initial read.
        executor.execute {
            val saveResult = cacheOperation("save retention") { config.setDiagnosticCacheRetentionDays(days) }
            if (saveResult.getOrNull() == false) DpisLog.w("cache management save retention returned false")
            val saved = saveResult.getOrDefault(false)
            val storedDays = if (saved) days else cacheOperation("reload retention") {
                config.diagnosticCacheRetentionDays
            }.getOrNull()
            updateUi {
                pendingRetentionWrites--
                if (storedDays != null) savedRetentionDays = storedDays
                if (!saved) showToast(R.string.cache_management_retention_save_failed)
                if (pendingRetentionWrites == 0) state = state.copy(retentionDays = savedRetentionDays)
            }
        }
    }

    fun launchSave(entry: DiagnosticPackageCache.Entry) {
        if (!state.fileActionsEnabled) return
        val selection = entry.selection
        state = state.copy(pendingSave = selection)
        if (!packageActions.launchSaveCachedDiagnosticPackage(selection)) {
            state = state.copy(pendingSave = null)
        }
    }

    fun onSaveResult(accepted: Boolean, uri: Uri?) {
        val selection = state.pendingSave
        state = state.copy(pendingSave = null, fileOperationRunning = accepted || state.fileOperationRunning)
        if (accepted) {
            packageActions.saveCachedDiagnosticPackage(uri, selection) {
                updateUi { queueSnapshot(finishFileOperation = true) }
            }
        }
    }

    fun sharePackage(entry: DiagnosticPackageCache.Entry) {
        if (!state.fileActionsEnabled) return
        state = state.copy(fileOperationRunning = true)
        share.start { onPrepared ->
            packageActions.prepareCachedDiagnosticShare(entry.selection, onPrepared)
        }
    }

    fun onShareResult() {
        state = state.copy(shareChooserPending = false)
    }

    fun clearCache() = changeCache("clear", R.string.cache_management_clear_failed, cleaning = true) {
        DiagnosticPackageCache.withFileOperations {
            val cleared = SafeCacheCleaner.clearAll(context)
            cacheClearMessage(cleared, SafeCacheCleaner.hasLegacyPublicFontDebugCache())
        }
    }

    fun deletePackage(entry: DiagnosticPackageCache.Entry) =
        changeCache("delete package", R.string.cache_management_delete_failed) {
            if (cache.delete(context.cacheDir, entry.selection)) return@changeCache null
            DpisLog.w("cache management delete package returned false")
            R.string.cache_management_delete_failed
        }

    private fun changeCache(operation: String, failureMessage: Int, cleaning: Boolean = false, change: () -> Int?) {
        if (!state.fileActionsEnabled) return
        state = state.copy(fileOperationRunning = true, cleaning = cleaning)
        queueSnapshot(finishFileOperation = true) { cacheOperation(operation, change).getOrElse { failureMessage } }
    }

    private fun queueSnapshot(
        finishFileOperation: Boolean = false,
        change: () -> Int? = { null },
    ) {
        executor.execute {
            val message = change()
            val snapshot = cacheOperation("read snapshot", ::readSnapshot)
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
        val (entries, usageBytes) = DiagnosticPackageCache.withFileOperations {
            cache.list(context.cacheDir) to SafeCacheCleaner.calculateCacheBytes(context)
        }
        return CacheSnapshot(entries, resolveAppLabels(entries), usageBytes)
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

internal inline fun <T> cacheOperation(operation: String, block: () -> T): Result<T> = try {
    Result.success(block())
} catch (failure: Exception) {
    DpisLog.e("cache management $operation failed", failure)
    Result.failure(failure)
}

internal fun cacheClearMessage(cleared: Boolean, hasLegacyPublicFontDebugCache: Boolean): Int = when {
    !cleared -> R.string.cache_management_clear_failed
    hasLegacyPublicFontDebugCache -> R.string.settings_clear_cache_legacy_public_file_blocked
    else -> R.string.settings_clear_cache_done
}
