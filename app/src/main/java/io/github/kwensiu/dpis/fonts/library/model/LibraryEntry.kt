package io.github.kwensiu.dpis.fonts.library.model

import java.util.Objects
import kotlin.math.max

class LibraryEntry @JvmOverloads internal constructor(
    @JvmField val id: String?,
    @JvmField val displayName: String?,
    @JvmField val sourceFileName: String?,
    @JvmField val storedFileName: String?,
    @JvmField val storedPath: String?,
    @JvmField val sha256: String?,
    @JvmField val importedAtEpochMs: Long,
    ttcIndex: Int = 0,
    collectionId: String? = collectionIdFromLegacyId(id),
    collectionDisplayName: String? = displayName,
    publicationStatus: PublicationStatus? = PublicationStatus.PRIVATE
) {
    @JvmField
    val ttcIndex: Int
    @JvmField
    val collectionId: String?
    @JvmField
    val collectionDisplayName: String?
    @JvmField
    val publicationStatus: PublicationStatus

    internal constructor(
        id: String?,
        displayName: String?,
        sourceFileName: String?,
        storedFileName: String?,
        storedPath: String?,
        sha256: String?,
        importedAtEpochMs: Long,
        ttcIndex: Int,
        collectionId: String?,
        publicationStatus: PublicationStatus
    ) : this(
        id, displayName, sourceFileName, storedFileName, storedPath, sha256, importedAtEpochMs,
        ttcIndex, collectionId, displayName, publicationStatus
    )

    init {
        this.ttcIndex = max(0, ttcIndex)
        val face = Face.fromLegacyId(id)
        this.collectionId = if (collectionId != null && !collectionId.isBlank())
            collectionId
        else
            if (face != null) face.collectionId else ""
        this.collectionDisplayName =
            if (collectionDisplayName != null && !collectionDisplayName.isBlank())
                collectionDisplayName
            else
                displayName
        this.publicationStatus = if (publicationStatus != null)
            publicationStatus
        else
            PublicationStatus.PRIVATE
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) {
            return true
        }
        if (other !is LibraryEntry) {
            return false
        }
        return importedAtEpochMs == other.importedAtEpochMs && ttcIndex == other.ttcIndex && id == other.id
                && displayName == other.displayName
                && sourceFileName == other.sourceFileName
                && storedFileName == other.storedFileName
                && storedPath == other.storedPath
                && sha256 == other.sha256
                && collectionId == other.collectionId
                && collectionDisplayName == other.collectionDisplayName
                && publicationStatus == other.publicationStatus
    }

    override fun hashCode(): Int {
        return Objects.hash(
            id,
            displayName,
            sourceFileName,
            storedFileName,
            storedPath,
            sha256,
            importedAtEpochMs,
            ttcIndex,
            collectionId,
            collectionDisplayName,
            publicationStatus
        )
    }

    companion object {
        private fun collectionIdFromLegacyId(id: String?): String? {
            val face = Face.fromLegacyId(id)
            return if (face != null) face.collectionId else ""
        }
    }
}
