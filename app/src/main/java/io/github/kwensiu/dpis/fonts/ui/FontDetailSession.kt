package io.github.kwensiu.dpis.fonts.ui

import android.content.pm.PackageManager
import android.widget.Toast
import io.github.kwensiu.dpis.R
import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.diagnostics.DpisLog
import io.github.kwensiu.dpis.fonts.library.store.LibraryConfigStore
import io.github.kwensiu.dpis.fonts.library.model.LibraryEntry
import io.github.kwensiu.dpis.fonts.library.store.LibraryStore
import io.github.kwensiu.dpis.fonts.library.store.LibraryStoreFactory
import io.github.kwensiu.dpis.fonts.library.model.PublicationStatus
import io.github.kwensiu.dpis.fonts.library.file.TypefaceLoader
import io.github.kwensiu.dpis.fonts.library.store.TypefaceCatalogCache
import io.github.kwensiu.dpis.runtime.ConfigStoreFactory
import io.github.kwensiu.dpis.runtime.delivery.PackageRuntimeProperties
import io.github.kwensiu.dpis.runtime.delivery.RuntimeConfigDelivery
import io.github.kwensiu.dpis.settings.LocalizedActivity

/**
 * Owns a single font collection's detail, rename, delete, and reference restore.
 * The Activity hosts [FontDetailContent].
 */
class FontDetailSession(
    private val activity: LocalizedActivity,
    private val fontId: String,
    private val onClose: () -> Unit,
) {
    private lateinit var fontLibraryStore: LibraryStore
    private lateinit var moduleConfigStore: DpisConfigStore
    private lateinit var configStore: LibraryConfigStore
    val presentation = FontDetailPresentation()

    fun start(): Boolean {
        fontLibraryStore = LibraryStoreFactory.createLocalFontLibraryStore(activity)
        moduleConfigStore = ConfigStoreFactory.createLocalModuleConfigStore(activity)
        configStore = LibraryStoreFactory.createFontLibraryConfigStore(moduleConfigStore)
        return refreshDetails()
    }

    fun onResume() {
        if (::fontLibraryStore.isInitialized) {
            refreshDetails()
        }
    }

    private fun refreshDetails(): Boolean {
        val entry = fontLibraryStore.findById(fontId)
        if (entry == null) {
            onClose()
            return false
        }
        val references = findReferences(entry)
        val file = fontLibraryStore.resolveFontFile(entry.id)
        presentation.show(
            FontDetailUiState(
                entry.collectionDisplayName.orEmpty(),
                entry.sourceFileName.orEmpty(),
                references.isNotEmpty(),
                entry.publicationStatus == PublicationStatus.PUBLISH_FAILED,
                if (file != null) TypefaceLoader.load(file, entry.ttcIndex) else null,
                references.map { FontReferenceUiItem(it.packageName, it.label) },
            ),
        )
        return true
    }

    fun confirmClearAppTypefaceByPackage(packageName: String) {
        val entry = fontLibraryStore.findById(fontId)
        if (entry == null) {
            onClose()
            return
        }
        val reference = findReferences(entry).firstOrNull { it.packageName == packageName } ?: return
        presentation.show(FontDetailDialog.Restore(reference.packageName, reference.label))
    }

    fun confirmDeleteForCurrentEntry() {
        val entry = fontLibraryStore.findById(fontId)
        if (entry == null) {
            onClose()
            return
        }
        val references = findReferences(entry)
        val title = activity.getString(R.string.font_library_delete_title)
        val confirm = activity.getString(R.string.font_library_delete_action)
        val message = if (references.isEmpty()) {
            activity.getString(R.string.font_library_delete_message, entry.collectionDisplayName)
        } else {
            activity.getString(
                R.string.font_library_delete_in_use_message,
                entry.collectionDisplayName,
                references.size,
            )
        }
        presentation.show(FontDetailDialog.Delete(title, message, confirm))
    }

    fun showFallbackExplanationDialog() {
        presentation.show(FontDetailDialog.Fallback)
    }

    fun promptRename() {
        val entry = fontLibraryStore.findById(fontId) ?: return
        presentation.show(FontDetailDialog.Rename(entry.collectionDisplayName.orEmpty()))
    }

    fun onRenameSubmit(name: String): Boolean {
        val result = fontLibraryStore.renameFont(fontId, name)
        if (result != LibraryStore.RenameResult.RENAMED) {
            showToast(
                if (result == LibraryStore.RenameResult.DUPLICATE_NAME) {
                    R.string.font_library_name_duplicate
                } else {
                    R.string.font_library_name_invalid
                },
            )
            return false
        }
        RuntimeConfigDelivery.publishLocalSnapshotAfterSave()
        TypefaceCatalogCache.invalidate(activity)
        refreshDetails()
        return true
    }

    fun onDeleteConfirm() {
        val entry = fontLibraryStore.findById(fontId)
        presentation.dismiss()
        if (entry == null) {
            onClose()
            return
        }
        val references = findReferences(entry)
        val result = if (references.isEmpty()) {
            fontLibraryStore.deleteFont(entry.id, ::isFontReferenced)
        } else {
            forceDeleteFont(entry, references)
        }
        handleDeleteResult(result)
    }

    private fun handleDeleteResult(result: LibraryStore.DeleteResult) {
        if (result == LibraryStore.DeleteResult.DELETED) {
            RuntimeConfigDelivery.publishLocalSnapshotAfterSave()
            TypefaceCatalogCache.invalidate(activity)
            onClose()
        } else {
            showToast(
                if (result == LibraryStore.DeleteResult.IN_USE) {
                    R.string.font_library_delete_in_use
                } else {
                    R.string.font_library_delete_failed
                },
            )
        }
    }

    private fun forceDeleteFont(
        entry: LibraryEntry,
        references: List<FontReference>,
    ): LibraryStore.DeleteResult =
        forceDeleteReferencedFont(
            references,
            configStore,
            delete = { fontLibraryStore.deleteFont(entry.id) { false } },
            synchronize = ::publishTypefaceReferences,
        )

    fun onRestoreConfirm() {
        val dialog = presentation.dialog as? FontDetailDialog.Restore ?: return
        presentation.dismiss()
        if (!configStore.clearTargetTypefaceId(dialog.packageName)) {
            showToast(R.string.font_library_restore_app_font_failed)
            return
        }
        PackageRuntimeProperties.shared.syncTypefaceAsync(dialog.packageName, moduleConfigStore) { synced ->
            if (!synced) activity.runOnUiThread {
                showToast(R.string.runtime_property_sync_incomplete)
            }
        }
        RuntimeConfigDelivery.publishLocalSnapshotAfterSave()
        refreshDetails()
    }

    fun onFallbackRetry() {
        presentation.dismiss()
        retryPublishedFallbacks()
    }

    private fun retryPublishedFallbacks() {
        Thread({
            val result = fontLibraryStore.retryPublishedFallbacks()
            activity.runOnUiThread {
                if (result.catalogUpdated) {
                    TypefaceCatalogCache.invalidate(activity)
                }
                refreshDetails()
                showToast(
                    if (result.catalogUpdated && result.publishedCollectionCount > 0) {
                        R.string.font_library_publication_retry_success
                    } else {
                        R.string.font_library_publication_retry_failed
                    },
                )
            }
        }, "dpis-font-library-publish-retry").start()
    }

    private fun findReferences(selected: LibraryEntry): List<FontReference> {
        val collectionFaceIds = fontLibraryStore.listFonts()
            .filter { it.collectionId == selected.collectionId }
            .map { it.id }
        val references = configStore.configuredPackages.mapNotNull { packageName ->
            val selectedId = configStore.getTargetTypefaceId(packageName) ?: return@mapNotNull null
            if (collectionFaceIds.contains(selectedId)) {
                FontReference(packageName, resolveAppLabel(packageName), selectedId)
            } else {
                null
            }
        }.toMutableList()
        references.sortWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.label })
        return references
    }

    private fun isFontReferenced(id: String): Boolean {
        val entry = fontLibraryStore.findById(id)
        return entry != null && findReferences(entry).isNotEmpty()
    }

    private fun publishTypefaceReferences(packages: List<String>) {
        PackageRuntimeProperties.shared.syncTypefacesAsync(packages, moduleConfigStore) { failures ->
            if (failures > 0) {
                activity.runOnUiThread { showToast(R.string.runtime_property_sync_incomplete) }
            }
        }
    }

    private fun resolveAppLabel(packageName: String): String {
        try {
            val info = activity.packageManager.getApplicationInfo(packageName, 0)
            val label = activity.packageManager.getApplicationLabel(info)
            if (label.isNotEmpty()) return label.toString()
        } catch (_: PackageManager.NameNotFoundException) {
        } catch (_: RuntimeException) {
        }
        return packageName
    }

    private fun showToast(id: Int) {
        Toast.makeText(activity, id, Toast.LENGTH_SHORT).show()
    }
}

internal class FontReference(
    val packageName: String,
    val label: String,
    val typefaceId: String,
)

internal fun forceDeleteReferencedFont(
    references: List<FontReference>,
    configStore: LibraryConfigStore,
    delete: () -> LibraryStore.DeleteResult,
    synchronize: (List<String>) -> Unit,
): LibraryStore.DeleteResult {
    val failedClear = references.indexOfFirst { !configStore.clearTargetTypefaceId(it.packageName) }
    // A failed SharedPreferences commit can still change in-memory values.
    val affected = if (failedClear < 0) references else references.subList(0, failedClear + 1)
    val result = if (failedClear < 0) delete() else LibraryStore.DeleteResult.DELETE_FAILED
    if (result != LibraryStore.DeleteResult.DELETED && !restoreTypefaceReferences(affected, configStore)) {
        val phase = if (failedClear < 0) "font deletion" else "force-delete setup"
        DpisLog.i("FONT_LIBRARY_AUDIT typeface reference rollback incomplete after $phase")
    }
    synchronize(affected.map { it.packageName })
    return result
}

internal fun restoreTypefaceReferences(
    references: List<FontReference>,
    configStore: LibraryConfigStore,
): Boolean {
    var restored = true
    for (reference in references) {
        if (!configStore.setTargetTypefaceId(reference.packageName, reference.typefaceId)) restored = false
    }
    return restored
}
