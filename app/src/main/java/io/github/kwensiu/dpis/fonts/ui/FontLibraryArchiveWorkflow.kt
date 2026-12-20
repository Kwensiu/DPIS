package io.github.kwensiu.dpis.fonts.ui

import android.content.Context
import android.net.Uri
import io.github.kwensiu.dpis.fonts.library.file.LibraryArchiveCodec
import io.github.kwensiu.dpis.fonts.library.store.LibraryStore
import java.io.IOException

/** Owns archive I/O; the session only translates results into presentation feedback. */
class FontLibraryArchiveWorkflow(
    private val context: Context,
    private val store: LibraryStore,
    private val onExported: (LibraryArchiveCodec.ExportResult?) -> Unit,
    private val onImported: (LibraryArchiveCodec.RestoreResult?) -> Unit,
) {
    fun export(uri: Uri) {
        Thread({
            var result: LibraryArchiveCodec.ExportResult? = null
            try {
                context.contentResolver.openOutputStream(uri)?.use { output ->
                    result = LibraryArchiveCodec.writeArchive(output, store)
                }
            } catch (_: IOException) {
            } catch (_: RuntimeException) {
            }
            val finalResult = result
            context.runOnUiThreadCompat { onExported(finalResult) }
        }, "dpis-font-library-export").start()
    }

    fun import(uri: Uri) {
        Thread({
            var result: LibraryArchiveCodec.RestoreResult? = null
            try {
                context.contentResolver.openInputStream(uri)?.use { input ->
                    result = LibraryArchiveCodec.restoreArchive(input, store, context.cacheDir)
                }
            } catch (_: IOException) {
            } catch (_: RuntimeException) {
            }
            val finalResult = result
            context.runOnUiThreadCompat { onImported(finalResult) }
        }, "dpis-font-library-import").start()
    }
}

private fun Context.runOnUiThreadCompat(action: () -> Unit) {
    (this as? android.app.Activity)?.runOnUiThread(action) ?: action()
}
