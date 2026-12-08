package com.dpis.module.config;

import com.dpis.module.SourceSmokeTestPaths;

import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.IOException;

public class ConfigBackupCodecSourceSmokeTest {
    @Test
    public void codecDefinesSchemaAndSupportedValueTypes() throws IOException {
        String source = read("src/main/java/com/dpis/module/backup/ConfigBackupCodec.kt");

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
        String codec = read("src/main/java/com/dpis/module/backup/ConfigBackupCodec.kt");
        String packageRegistry = read("src/main/java/com/dpis/module/config/PackageConfigRegistry.kt");
        String backupPolicy = read("src/main/java/com/dpis/module/backup/BackupKeyPolicy.kt");
        String backupHost = read("src/main/java/com/dpis/module/backup/ui/ConfigBackupHost.kt");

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
        assertTrue(backupPolicy.contains("font.library."));
    }

    @Test
    public void backupKeyPolicyKeepsRuntimeStateLocal() throws IOException {
        String policy = read("src/main/java/com/dpis/module/backup/BackupKeyPolicy.kt");
        assertTrue(policy.contains("font.library."));
        assertTrue(policy.contains("runtime."));
        assertTrue(policy.contains("isImportable"));
    }

    @Test
    public void codecExposesTypedDocumentBoundaryAndInputLimit() throws IOException {
        String codec = read("src/main/java/com/dpis/module/backup/ConfigBackupCodec.kt");
        assertTrue(codec.contains("decodeDocument"));
        assertTrue(codec.contains("MAX_JSON_CHARS"));
        assertTrue(read("src/main/java/com/dpis/module/backup/ConfigBackupRestorePolicy.kt")
                .contains("normalizeLegacyResolutionKeys"));
        assertTrue(read("src/main/java/com/dpis/module/backup/BackupModels.kt")
                .contains("BackupMetadata"));
    }

    @Test
    public void backupPolicyRejectsUnknownKeys() {
        org.junit.Assert.assertFalse(
                com.dpis.module.backup.BackupKeyPolicy.isImportable("unknown.preference"));
        org.junit.Assert.assertTrue(
                com.dpis.module.backup.BackupKeyPolicy.isImportable("package_config.com.example.viewport.width_dp"));
        org.junit.Assert.assertTrue(
                com.dpis.module.backup.BackupKeyPolicy.isImportable("fluid_cloud.hole_left"));
        org.junit.Assert.assertTrue(
                com.dpis.module.backup.BackupKeyPolicy.isImportable("ui.interface_scale_percent"));
    }

    private static String read(String relativePath) throws IOException {
        return SourceSmokeTestPaths.read(relativePath);
    }
}
