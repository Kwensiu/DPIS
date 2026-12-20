package io.github.kwensiu.dpis.fonts.library.file

import android.graphics.Typeface
import java.io.File
import java.io.FileDescriptor

object TypefaceLoader {
    @JvmStatic
    fun load(file: File?, ttcIndex: Int): Typeface? = loadFile(file, ttcIndex, null)

    internal fun loadWithFailure(
        file: File?,
        ttcIndex: Int,
        onFailure: (Throwable) -> Unit,
    ): Typeface? = loadFile(file, ttcIndex, onFailure)

    private fun loadFile(
        file: File?,
        ttcIndex: Int,
        onFailure: ((Throwable) -> Unit)?,
    ): Typeface? {
        if (file == null || !file.canRead() || ttcIndex < 0) return null
        val result =
            runCatching {
                // Without setFallback, Builder preserves load failure instead of returning DEFAULT.
                Typeface
                    .Builder(file)
                    .setTtcIndex(ttcIndex)
                    .build()
            }
        result
            .exceptionOrNull()
            ?.let { onFailure?.invoke(it) }
        return result.getOrNull()
    }

    /** A seekable descriptor is required because Typeface may mmap a TTC collection. */
    @JvmStatic
    fun load(descriptor: FileDescriptor?, ttcIndex: Int): Typeface? {
        if (descriptor == null || !descriptor.valid() || ttcIndex < 0) return null
        return try {
            Typeface.Builder(descriptor)
                .setTtcIndex(ttcIndex)
                .build()
        } catch (_: Throwable) {
            null
        }
    }
}
