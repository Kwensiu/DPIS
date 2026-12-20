package io.github.kwensiu.dpis.backup

data class BackupDocument(
    @JvmField val metadata: BackupMetadata,
    @JvmField val entries: Map<String, Any?>,
    /** Optional Modern LSPosed application scope; never part of config entries. */
    @JvmField val moduleScope: List<String> = emptyList(),
)

data class BackupMetadata(
    @JvmField val schemaVersion: Int,
    @JvmField val createdAtEpochMs: Long,
    @JvmField val packageName: String,
    @JvmField val appVersionCode: Long,
    @JvmField val appVersionName: String
)
