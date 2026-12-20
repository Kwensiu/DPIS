package io.github.kwensiu.dpis.fonts.library.file

import java.io.File

object PublishedFontFileResolver {
    private val publicFontDirectory = File("/data/local/tmp")

    @JvmStatic
    fun resolve(typefaceId: String?): File? = resolveInDirectory(publicFontDirectory, typefaceId)

    @JvmStatic
    fun resolveInDirectory(
        directory: File?,
        typefaceId: String?,
    ): File? = candidatesInDirectory(directory, typefaceId).firstOrNull()

    @JvmStatic
    fun candidates(typefaceId: String?): Sequence<File> = candidatesInDirectory(publicFontDirectory, typefaceId)

    @JvmStatic
    fun candidatesInDirectory(
        directory: File?,
        typefaceId: String?,
    ): Sequence<File> {
        if (directory == null || typefaceId.isNullOrBlank()) return emptySequence()
        return sequence {
            for (extension in listOf(".ttf", ".otf", ".ttc")) {
                File(directory, "dpis_$typefaceId$extension")
                    .takeIf { it.isFile }
                    ?.let { yield(it) }
            }
            val collectionId = stripTtcFaceSuffix(typefaceId)
            if (collectionId != typefaceId) {
                File(directory, "dpis_$collectionId.ttc")
                    .takeIf { it.isFile }
                    ?.let { yield(it) }
            }
        }
    }

    private fun stripTtcFaceSuffix(typefaceId: String): String {
        val marker = typefaceId.lastIndexOf("_ttc_")
        if (marker <= 0 || marker + 5 >= typefaceId.length) return typefaceId
        if (!typefaceId.substring(marker + 5).all(Char::isDigit)) return typefaceId
        return typefaceId.substring(0, marker)
    }
}
