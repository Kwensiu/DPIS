package io.github.kwensiu.dpis.backup.ui

import android.content.ContentResolver
import io.github.kwensiu.dpis.FakePrefs
import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.templates.QuickTemplateStore
import io.github.kwensiu.dpis.templates.TemplateConfigValue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ConfigBackupCoordinatorTest {
    @Test
    fun successfulReplacementClearsOnlyRemovedOwnerPackagesBeforePublishingCommittedSnapshot() {
        val configStore = DpisConfigStore(FakePrefs(), 10)
        val removed = "com.example.removed"
        val retained = "com.example.retained"
        val added = "com.example.added"
        assertTrue(configStore.setTargetTypefaceId(removed, "font_old"))
        assertTrue(configStore.setTargetTypefaceId(retained, "font_keep"))
        val events = mutableListOf<String>()
        val removedTargets = mutableListOf<Pair<Int, Set<String>>>()
        var publishedPackages: Set<String?>? = null
        val coordinator = ConfigBackupCoordinator(
            object : ContentResolver(null) {},
            configStore,
            QuickTemplateStore(FakePrefs()),
            onPackagesRemoved = { owner, packages ->
                assertEquals(setOf(retained, added), configStore.getConfiguredPackages())
                removedTargets.add(owner to packages)
                events.add("clear")
            },
            publishRestoredSnapshot = {
                publishedPackages = configStore.getConfiguredPackages()
                events.add("publish")
            },
        )

        assertTrue(coordinator.restoreEntries(mapOf(
            "package_config.$retained.font.scale_percent" to 140,
            "package_config.$added.font.scale_percent" to 160,
        )))

        assertEquals(listOf("clear"), events)
        coordinator.publishRestoredConfig(ConfigBackupCoordinator.Result.success())

        assertEquals(listOf(10 to setOf(removed)), removedTargets)
        assertEquals(listOf("clear", "publish"), events)
        assertEquals(setOf(retained, added), publishedPackages)
    }

    @Test
    fun templateRestoreFailureRollsBackConfigAndAnEmptyTemplateCatalog() {
        val configPrefs = FakePrefs()
        configPrefs.edit().putInt("package_config.com.example.app.font.scale_percent", 140).commit()
        val configStore = DpisConfigStore(configPrefs, 999)
        val templatePrefs = FakePrefs()
        templatePrefs.setCommitResults(false, true)
        val templateStore = QuickTemplateStore(templatePrefs)
        val resolver = object : ContentResolver(null) {}
        var published = false
        val coordinator = ConfigBackupCoordinator(
            resolver,
            configStore,
            templateStore,
            ::unexpectedCleanup,
            publishRestoredSnapshot = { published = true },
        )

        val failure = coordinator.restoreEntriesResult(
            mapOf(
                "package_config.com.example.incoming.font.scale_percent" to 160,
                "template.ids" to setOf("template_new"),
                "template.template_new.name" to "Incoming",
                "template.template_new.updated_at" to 2L,
            ),
        )

        assertEquals(ConfigBackupCoordinator.Code.RESTORE_ERROR, failure)
        coordinator.publishRestoredConfig(ConfigBackupCoordinator.Result.failure(failure!!))

        assertFalse(published)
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
        val coordinator = ConfigBackupCoordinator(resolver, configStore, templateStore, ::unexpectedCleanup)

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
        val coordinator = ConfigBackupCoordinator(
            object : ContentResolver(null) {}, configStore, templateStore, ::unexpectedCleanup,
        )

        val result = coordinator.restoreEntriesResult(
            mapOf(
                "package_config.com.example.incoming.font.scale_percent" to 160,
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
        val coordinator = ConfigBackupCoordinator(
            object : ContentResolver(null) {}, configStore, templateStore, ::unexpectedCleanup,
        )

        val result = coordinator.restoreEntriesResult(
            mapOf("package_config.com.example.incoming.font.scale_percent" to 160),
        )

        assertEquals(ConfigBackupCoordinator.Code.ROLLBACK_ERROR, result)
        assertEquals(140, configPrefs.getInt("package_config.com.example.app.font.scale_percent", 0))
        assertEquals(listOf("local"), templateStore.readAll().map { it.id })
    }

    @Test
    fun unsuccessfulRestoreResultsNeverPublishSnapshot() {
        var published = false
        val coordinator = ConfigBackupCoordinator(
            object : ContentResolver(null) {},
            DpisConfigStore(FakePrefs(), 10),
            QuickTemplateStore(FakePrefs()),
            ::unexpectedCleanup,
            publishRestoredSnapshot = { published = true },
        )

        for (code in ConfigBackupCoordinator.Code.entries) {
            if (code == ConfigBackupCoordinator.Code.SUCCESS) continue
            coordinator.publishRestoredConfig(ConfigBackupCoordinator.Result.failure(code))
        }

        assertFalse(published)
    }

    private fun unexpectedCleanup(owner: Int, packages: Set<String>): Unit =
        throw AssertionError("Unexpected property clear for user $owner: $packages")
}
