package io.github.kwensiu.dpis.config

enum class ConfigBackupReplaceStage { MANAGED_CONFIG, LEGACY_MIGRATION, LEGACY_MIRROR, ROLLBACK }

class ConfigBackupReplaceResult private constructor(
    @JvmField val success: Boolean,
    @JvmField val failedStage: ConfigBackupReplaceStage?
) {
    fun isSuccess(): Boolean = success

    companion object {
        @JvmStatic fun success() = ConfigBackupReplaceResult(true, null)
        @JvmStatic fun failed(stage: ConfigBackupReplaceStage) = ConfigBackupReplaceResult(false, stage)
    }
}
