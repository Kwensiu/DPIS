package io.github.kwensiu.dpis.backup

import io.github.kwensiu.dpis.config.ConfigBackupKeyPolicy

import org.json.JSONException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test

class ConfigBackupCodecTest {
    @Test
    fun roundTrip_preservesSupportedPortableValues() {
        val entries = linkedMapOf<String, Any?>(
            "package_config.com.example.viewport.width_dp" to 360,
            "package_config.com.example.font.typeface_id" to "font_example",
            "default_config.font.scale_percent" to 125,
            "template.compact.name" to "Compact",
            "template.compact.selected_packages" to linkedSetOf("com.example", "com.other"),
            "ui.interface_scale_percent" to 110,
        )

        assertEquals(entries, ConfigBackupCodec.decode(ConfigBackupCodec.encode(entries)))
    }

    @Test
    fun documentRoundTrip_preservesOptionalModuleScopeOutsideEntries() {
        val document = ConfigBackupCodec.decodeDocument(
            ConfigBackupCodec.encode(
                mapOf("ui.interface_scale_percent" to 110),
                listOf("com.example.app", "android", "com.android.settings"),
            ),
        )

        assertEquals(listOf("com.android.settings", "com.example.app"), document.moduleScope)
        assertEquals(110, document.entries["ui.interface_scale_percent"])
        assertFalse(document.entries.containsKey("moduleScope"))
    }

    @Test
    fun documentRejectsNonStringModuleScopeEntries() {
        val encoded = ConfigBackupCodec.encode(mapOf("ui.interface_scale_percent" to 110))
            .replace("\n}", ",\n  \"moduleScope\": [42]\n}")

        assertThrows(IllegalArgumentException::class.java) {
            ConfigBackupCodec.decodeDocument(encoded)
        }
    }

    @Test
    fun encode_rejectsUnsupportedValueForPortableKey() {
        val error = assertThrows(JSONException::class.java) {
            ConfigBackupCodec.encode(mapOf("ui.interface_scale_percent" to Double.NaN))
        }

        assertTrue(error.message.orEmpty().contains("Unsupported backup value type"))
    }

    @Test
    fun encode_excludesUnknownKeysButKeepsKnownPortableKeys() {
        val decoded = ConfigBackupCodec.decode(
            ConfigBackupCodec.encode(
                mapOf(
                    "ui.interface_scale_percent" to 110,
                    "ui.temporary_preview" to true,
                ),
            ),
        )

        assertEquals(110, decoded["ui.interface_scale_percent"])
        assertFalse(decoded.containsKey("ui.temporary_preview"))
    }

    @Test
    fun encodeFiltersNonStringSetMembers() {
        val decoded = ConfigBackupCodec.decode(
            ConfigBackupCodec.encode(
                mapOf("font.hook_domains" to linkedSetOf<Any?>("activity", 42, null)),
            ),
        )

        assertEquals(setOf("activity"), decoded["font.hook_domains"])
    }

    @Test
    fun backupPolicy_rejectsUnknownFieldsInsideKnownDomains() {
        assertTrue(ConfigBackupKeyPolicy.isImportable("package_config.com.example.viewport.width_dp"))
        assertTrue(ConfigBackupKeyPolicy.isImportable("wechat.com.example.dpi"))
        assertTrue(ConfigBackupKeyPolicy.isImportable("template.compact.config.font.typeface_id"))
        assertFalse(ConfigBackupKeyPolicy.isImportable("ui.temporary_preview"))
        assertFalse(ConfigBackupKeyPolicy.isImportable("global.debug_override"))
        assertFalse(ConfigBackupKeyPolicy.isImportable("template.compact.temporary_state"))
    }

    @Test
    fun decodeRejectsMissingMetadataAndUnknownSchema() {
        val encoded = ConfigBackupCodec.encode(mapOf("ui.interface_scale_percent" to 110))
        val missingMetadata = encoded.replace(Regex(",\\n  \"appVersionName\": \"[^\"]*\""), "")
        assertThrows(IllegalArgumentException::class.java) {
            ConfigBackupCodec.decode(missingMetadata)
        }

        val unknownSchema = encoded.replace(Regex("\\\"schemaVersion\\\": \\d+"), "\"schemaVersion\": 99")
        assertThrows(IllegalArgumentException::class.java) {
            ConfigBackupCodec.decode(unknownSchema)
        }
    }

    @Test
    fun decodeSupportsLegacySchemasAndRejectsMalformedSections() {
        val legacyV1 = "{\"schemaVersion\":1,\"entries\":{\"ui.interface_scale_percent\":{\"type\":\"int\",\"value\":110}}}"
        assertEquals(110, ConfigBackupCodec.decode(legacyV1)["ui.interface_scale_percent"])

        val legacyV2 = "{\"schemaVersion\":2,\"entries\":{\"ui.interface_scale_percent\":{\"type\":\"int\",\"value\":110}}}"
        assertEquals(110, ConfigBackupCodec.decode(legacyV2)["ui.interface_scale_percent"])

        assertThrows(IllegalArgumentException::class.java) {
            ConfigBackupCodec.decode("{\"schemaVersion\":3,\"packageName\":\"${io.github.kwensiu.dpis.BuildConfig.APPLICATION_ID}\",\"createdAtEpochMs\":1,\"appVersionCode\":1,\"appVersionName\":\"x\",\"packageConfigs\":{\"pkg\":null}}")
        }
    }

    @Test
    fun decodeSchemaThreeStillRequiresPortableBackupIdentity() {
        assertThrows(IllegalArgumentException::class.java) {
            ConfigBackupCodec.decode("{\"schemaVersion\":3,\"packageConfigs\":{}}")
        }
    }
}
