package io.github.kwensiu.dpis.config;

import io.github.kwensiu.dpis.SourceSmokeTestPaths;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.IOException;

public class ConfigBackupCodecSourceSmokeTest {
    @Test
    public void codecDefinesSchemaAndSupportedValueTypes() throws IOException {
        String source = read("src/main/java/io/github/kwensiu/dpis/backup/ConfigBackupCodec.kt");

        assertTrue(source.contains("SCHEMA_VERSION = 4"));
        assertTrue(source.contains("KEY_PACKAGE_CONFIGS"));
        assertTrue(source.contains("KEY_RESOLUTION_CONFIGS"));
        assertTrue(source.contains("KEY_GLOBAL"));
        assertTrue(source.contains("KEY_DEFAULT_PREFILL"));
        assertTrue(source.contains("KEY_TEMPLATES"));
        assertTrue(source.contains("KEY_MODULE_SCOPE"));
        assertTrue(source.contains("decodeModuleScope"));
        assertTrue(source.contains("decodeSchemaV1"));
        assertTrue(source.contains("decodeSchemaV2"));
        assertTrue(source.contains("packageConfigs"));
        assertTrue(source.contains("defaultPrefill"));
        assertTrue(source.contains("package_config."));
        assertTrue(source.contains("fieldKeyFromRemainder"));
        assertTrue(source.contains("KEY_TYPE"));
        assertTrue(source.contains("KEY_VALUE"));
        assertTrue(source.contains("return when (val type ="));
        assertTrue(source.contains("Unsupported backup schema version"));
        assertTrue(source.contains("Unsupported backup value type"));
    }

    @Test
    public void codecSupportsTypefaceIdStringEntries() throws IOException {
        String codec = read("src/main/java/io/github/kwensiu/dpis/backup/ConfigBackupCodec.kt");
        String packageRegistry = read("src/main/java/io/github/kwensiu/dpis/config/PackageConfigRegistry.kt");
        String configKeyPolicy = read("src/main/java/io/github/kwensiu/dpis/config/ConfigBackupKeyPolicy.kt");
        String backupHost = read("src/main/java/io/github/kwensiu/dpis/backup/ui/ConfigBackupHost.kt");

        assertTrue(packageRegistry.contains("font.$packageName.typeface_id"));
        assertTrue(backupHost.contains("ConfigBackupCoordinator"));
        assertTrue(backupHost.contains(".export(uri)"));
        assertTrue(codec.contains("putPackageConfigEntry"));
        assertTrue(codec.contains("putPackageOwnedConfigEntry"));
        assertTrue(codec.contains("putDefaultPrefillEntry"));
        assertTrue(codec.contains("putTemplateEntry"));
        assertTrue(codec.contains("decodePackageConfigsInto"));
        assertTrue(codec.contains("decodePackageOwnedConfigsInto"));
        assertTrue(codec.contains("decodeTemplatesInto"));
        assertTrue(backupHost.contains(".restore(uri)"));
        assertTrue(configKeyPolicy.contains("font.library."));
    }

    @Test
    public void missingRestoreStoreMarksRestoreAsFailed() throws IOException {
        String host = read("src/main/java/io/github/kwensiu/dpis/backup/ui/ConfigBackupHost.kt");
        int restoreStart = host.indexOf("private fun restoreReady(");
        int restoreEnd = host.indexOf("private fun runRestoreIfReady(", restoreStart);
        assertTrue(restoreStart >= 0);
        assertTrue(restoreEnd > restoreStart);
        String restore = host.substring(restoreStart, restoreEnd);
        int missingStoreStart = restore.indexOf("if (store == null)");
        int missingStoreEnd = restore.indexOf("Thread({", missingStoreStart);
        assertTrue(missingStoreStart >= 0);
        assertTrue(missingStoreEnd > missingStoreStart);
        assertTrue(
                restore.substring(missingStoreStart, missingStoreEnd)
                        .contains("port.onRestoreFailed()"));
    }

    @Test
    public void configBackupKeyPolicyKeepsRuntimeStateLocal() throws IOException {
        String policy = read("src/main/java/io/github/kwensiu/dpis/config/ConfigBackupKeyPolicy.kt");
        assertTrue(policy.contains("font.library."));
        assertTrue(policy.contains("runtime."));
        assertTrue(policy.contains("isImportable"));
    }

    @Test
    public void codecExposesTypedDocumentBoundaryAndInputLimit() throws IOException {
        String codec = read("src/main/java/io/github/kwensiu/dpis/backup/ConfigBackupCodec.kt");
        assertTrue(codec.contains("decodeDocument"));
        assertTrue(codec.contains("MAX_JSON_CHARS"));
        assertTrue(read("src/main/java/io/github/kwensiu/dpis/backup/ConfigBackupRestorePolicy.kt")
                .contains("normalizeLegacyResolutionKeys"));
        assertTrue(read("src/main/java/io/github/kwensiu/dpis/backup/BackupModels.kt")
                .contains("BackupMetadata"));
    }

    @Test
    public void configBackupKeyPolicyRejectsUnknownKeys() {
        org.junit.Assert.assertFalse(
                io.github.kwensiu.dpis.config.ConfigBackupKeyPolicy.isImportable("unknown.preference"));
        org.junit.Assert.assertTrue(
                io.github.kwensiu.dpis.config.ConfigBackupKeyPolicy.isImportable("package_config.com.example.viewport.width_dp"));
        org.junit.Assert.assertTrue(
                io.github.kwensiu.dpis.config.ConfigBackupKeyPolicy.isImportable("fluid_cloud.hole_left"));
        org.junit.Assert.assertTrue(
                io.github.kwensiu.dpis.config.ConfigBackupKeyPolicy.isImportable("ui.interface_scale_percent"));
    }

    @Test
    public void configStorageDoesNotDependOnBackupFeatureTypes() throws IOException {
        String snapshotRepository = read(
                "src/main/java/io/github/kwensiu/dpis/config/ConfigSnapshotRepository.kt");
        String configStore = read("src/main/java/io/github/kwensiu/dpis/config/PackageConfigStore.kt");

        assertFalse(snapshotRepository.contains("io.github.kwensiu.dpis.backup."));
        assertFalse(configStore.contains("io.github.kwensiu.dpis.backup."));
    }

    private static String read(String relativePath) throws IOException {
        return SourceSmokeTestPaths.read(relativePath);
    }
}
