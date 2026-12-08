package com.dpis.module.fonts.library.model

enum class FileKind(@JvmField val extension: String) {
    TTF(".ttf"),
    OTF(".otf"),
    TTC(".ttc"),
    UNSUPPORTED("")
}
