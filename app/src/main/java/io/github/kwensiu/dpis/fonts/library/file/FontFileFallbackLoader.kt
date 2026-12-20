package io.github.kwensiu.dpis.fonts.library.file

import java.io.File

object FontFileFallbackLoader {
    @JvmStatic
    fun <T : Any> load(
        catalogFile: File?,
        publishedFiles: Sequence<File>,
        ttcIndex: Int,
        loadCandidate: (File, Int) -> T?,
    ): T? {
        if (ttcIndex < 0) return null
        return sequence {
            catalogFile?.let { yield(it) }
            yieldAll(publishedFiles)
        }.firstNotNullOfOrNull { file ->
            if (file.canRead()) loadCandidate(file, ttcIndex) else null
        }
    }
}
