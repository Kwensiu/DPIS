package com.dpis.module.backup.ui

import android.content.ContentResolver
import com.dpis.module.FakePrefs
import com.dpis.module.config.DpisConfigStore
import com.dpis.module.templates.QuickTemplateStore
import com.dpis.module.templates.TemplateConfigValue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ConfigBackupCoordinatorTest {
    @Test
    fun templateRestoreFailureRollsBackConfigAndAnEmptyTemplateCatalog() {
        val configPrefs = FakePrefs()
        configPrefs.edit().putInt("package_config.com.example.app.font.scale_percent", 140).commit()
        val configStore = DpisConfigStore(configPrefs, 999)
        val templatePrefs = FakePrefs()
        templatePrefs.setCommitResults(false, true)
        val templateStore = QuickTemplateStore(templatePrefs)
        val resolver = object : ContentResolver(null) {}
        val coordinator = ConfigBackupCoordinator(resolver, configStore, templateStore)

        val restored = coordinator.restoreEntries(
            mapOf(
                "package_config.com.example.app.font.scale_percent" to 160,
                "template.ids" to setOf("template_new"),
                "template.template_new.name" to "Incoming",
                "template.template_new.updated_at" to 2L,
            ),
        )

        assertFalse(restored)
        assertEquals(140, configPrefs.getInt("package_config.com.example.app.font.scale_percent", 0))
        assertTrue(templateStore.readAll().isEmpty())
    }
    @Test
    fun archiveWithoutTemplateEntriesLeavesLocalTemplatesUntouched() {
        val configStore = DpisConfigStore(FakePrefs(), 999)
        val templateStore = QuickTemplateStore(FakePrefs())
        assertTrue(
            templateStore.save(
                QuickTemplateStore.QuickTemplate(
                    "local",
                    "Local",
                    1L,
                    linkedSetOf<String?>(),
                    TemplateConfigValue.EMPTY,
                ),
            ),
        )
        val resolver = object : ContentResolver(null) {}
        val coordinator = ConfigBackupCoordinator(resolver, configStore, templateStore)

        assertTrue(
            coordinator.restoreEntries(
                mapOf("package_config.com.example.app.font.scale_percent" to 150),
            ),
        )

        assertEquals("Local", templateStore.read("local")!!.name)
    }
    @Test
    fun managedConfigCommitFailureRestoresPackageAndTemplateState() {
        val configPrefs = FakePrefs()
        configPrefs.edit().putInt("package_config.com.example.app.font.scale_percent", 140).commit()
        configPrefs.setCommitResultsApplyingBeforeFailure(false, true)
        val configStore = DpisConfigStore(configPrefs, 999)
        val templateStore = QuickTemplateStore(FakePrefs())
        assertTrue(
            templateStore.save(
                QuickTemplateStore.QuickTemplate(
                    "local",
                    "Local",
                    1L,
                    linkedSetOf<String?>(),
                    TemplateConfigValue.EMPTY,
                ),
            ),
        )
        val coordinator = ConfigBackupCoordinator(object : ContentResolver(null) {}, configStore, templateStore)

        val result = coordinator.restoreEntriesResult(
            mapOf(
                "package_config.com.example.app.font.scale_percent" to 160,
                "template.ids" to setOf("incoming"),
                "template.incoming.name" to "Incoming",
                "template.incoming.updated_at" to 2L,
            ),
        )

        assertEquals(ConfigBackupCoordinator.Code.RESTORE_ERROR, result)
        assertEquals(140, configPrefs.getInt("package_config.com.example.app.font.scale_percent", 0))
        assertEquals(listOf("local"), templateStore.readAll().map { it.id })
    }

    @Test
    fun failedManagedConfigRollbackIsReportedAsRollbackError() {
        val configPrefs = FakePrefs()
        configPrefs.edit().putInt("package_config.com.example.app.font.scale_percent", 140).commit()
        configPrefs.setCommitResultsApplyingBeforeFailure(false, false)
        val configStore = DpisConfigStore(configPrefs, 999)
        val templateStore = QuickTemplateStore(FakePrefs())
        assertTrue(
            templateStore.save(
                QuickTemplateStore.QuickTemplate(
                    "local",
                    "Local",
                    1L,
                    linkedSetOf<String?>(),
                    TemplateConfigValue.EMPTY,
                ),
            ),
        )
        val coordinator = ConfigBackupCoordinator(object : ContentResolver(null) {}, configStore, templateStore)

        val result = coordinator.restoreEntriesResult(
            mapOf("package_config.com.example.app.font.scale_percent" to 160),
        )

        assertEquals(ConfigBackupCoordinator.Code.ROLLBACK_ERROR, result)
        assertEquals(140, configPrefs.getInt("package_config.com.example.app.font.scale_percent", 0))
        assertEquals(listOf("local"), templateStore.readAll().map { it.id })
    }

}
