package com.dpis.module.fonts.library.model

/** Describes whether a catalogued font is readable outside the app sandbox. */
enum class PublicationStatus {
    PRIVATE,
    PUBLISHED,
    PUBLISH_FAILED;

    companion object {
        @JvmStatic
        fun fromStoredValue(value: String?): PublicationStatus {
            if (value.isNullOrBlank()) return PRIVATE
            return try {
                valueOf(value)
            } catch (_: IllegalArgumentException) {
                PRIVATE
            }
        }
    }
}
