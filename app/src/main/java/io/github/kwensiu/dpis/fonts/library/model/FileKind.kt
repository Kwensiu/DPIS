package io.github.kwensiu.dpis.fonts.library.model

enum class FileKind(@JvmField val extension: String) {
    TTF(".ttf"),
    OTF(".otf"),
    TTC(".ttc"),
    UNSUPPORTED("")
}
