package io.github.kwensiu.dpis.backup.ui

import android.content.ContentResolver
import android.net.Uri
import io.github.kwensiu.dpis.backup.ConfigBackupCodec
import io.github.kwensiu.dpis.backup.ConfigBackupRestorePolicy
import io.github.kwensiu.dpis.config.ConfigBackupReplaceStage
import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.config.PackageIdentity
import io.github.kwensiu.dpis.templates.QuickTemplateStore
import java.io.IOException
import java.nio.charset.StandardCharsets

/** Coordinates portable backup I/O and cross-store restore semantics. */
class ConfigBackupCoordinator(
    private val resolver: ContentResolver,
    private val configStore: DpisConfigStore,
    private val templateStore: QuickTemplateStore,
    private val onPackagesRemoved: (ownerUserId: Int, packages: Set<String>) -> Unit,
    private val moduleScopeSupplier: () -> List<String> = { emptyList() },
    private val publishRestoredSnapshot: () -> Unit = {},
) {
    enum class Code { SUCCESS, INVALID_FILE, IO_ERROR, RESTORE_ERROR, ROLLBACK_ERROR }

    class Result private constructor(
        @JvmField val code: Code,
        @JvmField val cause: Throwable?,
        @JvmField val moduleScope: List<String>,
    ) {
        fun isSuccess() = code == Code.SUCCESS
        companion object {
            @JvmStatic fun success(moduleScope: List<String> = emptyList()) =
                Result(Code.SUCCESS, null, moduleScope)
            @JvmStatic fun failure(code: Code, cause: Throwable? = null) =
                Result(code, cause, emptyList())
        }
    }

    internal fun publishRestoredConfig(result: Result) {
        if (result.isSuccess()) {
            publishRestoredSnapshot()
        }
    }

    fun export(uri: Uri?): Result {
        if (uri == null) return Result.failure(Code.IO_ERROR)
        val entries = configStore.snapshotBackup().entries
            .mapNotNull { (key, value) -> key?.let { it to value } }
            .toMap(LinkedHashMap<String, Any?>())
            .also { templateStore.copyToBackup(it) }
        return try {
            resolver.openOutputStream(uri)?.use { output ->
                output.write(
                    ConfigBackupCodec.encode(entries, moduleScopeSupplier()).toByteArray(StandardCharsets.UTF_8),
                )
            } ?: return Result.failure(Code.IO_ERROR)
            Result.success()
        } catch (error: Exception) {
            Result.failure(Code.IO_ERROR, error)
        }
    }

    fun snapshotCurrentEntries(): Map<String, Any?> {
        val entries = LinkedHashMap<String, Any?>()
        configStore.snapshotBackup().entries.forEach { (key, value) ->
            if (key != null) entries[key] = value
        }
        templateStore.copyToBackup(entries)
        return entries
    }

    fun restoreEntries(entries: Map<String, Any?>): Boolean = restoreEntriesResult(entries) == null

    internal fun restoreEntriesResult(entries: Map<String, Any?>): Code? {
        val incoming = LinkedHashMap(entries)
        ConfigBackupRestorePolicy.normalizeIncoming(incoming)
        return restoreIncoming(incoming, snapshotCurrentEntries())
    }

    private fun restoreIncoming(
        incoming: MutableMap<String, Any?>,
        snapshot: Map<String, Any?>,
    ): Code? {
        val previousPackages = configStore.getConfiguredPackages()
        val replaceResult = configStore.replaceBackupResult(
            ConfigBackupRestorePolicy.configEntries(incoming),
        )
        if (!replaceResult.isSuccess()) {
            return when (replaceResult.failedStage) {
                ConfigBackupReplaceStage.MANAGED_CONFIG -> {
                    val rolledConfig = configStore.replaceBackup(
                        ConfigBackupRestorePolicy.configEntries(snapshot),
                    )
                    val rolledTemplates = templateStore.restoreExactFromBackup(LinkedHashMap(snapshot))
                    if (rolledConfig && rolledTemplates) Code.RESTORE_ERROR else Code.ROLLBACK_ERROR
                }
                ConfigBackupReplaceStage.ROLLBACK -> Code.ROLLBACK_ERROR
                else -> Code.RESTORE_ERROR
            }
        }
        if (!QuickTemplateStore.containsTemplateEntries(incoming) || templateStore.restoreFromBackup(incoming)) {
            previousPackages.removeAll(configStore.getConfiguredPackages())
            val removed = previousPackages.mapNotNullTo(LinkedHashSet()) { packageName ->
                packageName?.takeIf(PackageIdentity::isValidPackageName)
            }
            if (removed.isNotEmpty()) {
                onPackagesRemoved(configStore.packageConfigOwnerUserId(), removed)
            }
            return null
        }
        val rolledConfig = configStore.replaceBackup(ConfigBackupRestorePolicy.configEntries(snapshot))
        val rolledTemplates = templateStore.restoreExactFromBackup(LinkedHashMap(snapshot))
        return if (rolledConfig && rolledTemplates) Code.RESTORE_ERROR else Code.ROLLBACK_ERROR
    }

    fun restore(uri: Uri?): Result {
        if (uri == null) return Result.failure(Code.INVALID_FILE)
        val payload = try {
            resolver.openInputStream(uri)?.use(ConfigBackupRestorePolicy::readLimited)
                ?: return Result.failure(Code.IO_ERROR)
        } catch (error: IOException) {
            return Result.failure(Code.IO_ERROR, error)
        }
        val document = try {
            ConfigBackupCodec.decodeDocument(payload)
        } catch (error: Exception) {
            return Result.failure(Code.INVALID_FILE, error)
        }
        val incoming = document.entries
            .mapNotNull { (key, value) -> key?.let { it to value } }
            .toMap(LinkedHashMap<String, Any?>())
        if (ConfigBackupRestorePolicy.hasUnknownKeys(incoming)) {
            return Result.failure(Code.INVALID_FILE, IllegalArgumentException("Unknown backup key"))
        }
        ConfigBackupRestorePolicy.normalizeIncoming(incoming)
        val snapshot = snapshotCurrentEntries()
        val restoreError = restoreIncoming(incoming, snapshot)
        return if (restoreError == null) {
            Result.success(document.moduleScope)
        } else {
            Result.failure(restoreError)
        }
    }
}
