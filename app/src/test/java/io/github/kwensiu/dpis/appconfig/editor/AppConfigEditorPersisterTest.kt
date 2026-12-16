package io.github.kwensiu.dpis.appconfig.editor

import io.github.kwensiu.dpis.FakePrefs
import io.github.kwensiu.dpis.appconfig.AppConfigSaveHandler
import io.github.kwensiu.dpis.applist.AppListItem
import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.fonts.runtime.FontApplyMode
import io.github.kwensiu.dpis.viewport.ViewportApplyMode
import io.github.kwensiu.dpis.viewport.ViewportTargetSpec
import io.github.kwensiu.dpis.viewport.ViewportTargetType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppConfigEditorPersisterTest {
    @Test
    fun persistMapsParsedDraftOntoTheSharedSaveHandler() {
        val store = DpisConfigStore(FakePrefs())
        val item = AppListItem(
            "Example",
            "com.example.app",
            false,
            true,
            null,
            ViewportApplyMode.OFF,
            null,
            FontApplyMode.OFF,
            null,
            true,
            false,
            false,
            null,
        )
        val persister = AppConfigEditorPersister(
            AppConfigSaveHandler(),
            { true },
            { true },
            { store },
        )
        val draft = EditorDraft(
            item.packageName,
            "100",
            "100",
            "600",
            ViewportTargetType.RELATIVE_SCALE,
            "140",
            FontApplyMode.SYSTEM_EMULATION,
            null,
            null,
            ViewportApplyMode.AUTO,
            false,
            false,
            "",
            true,
            true,
        )

        val result = persister.persist(
            item,
            draft,
            ViewportTargetSpec.relativeScale(100000),
            140,
        )

        assertTrue(result.success)
        assertEquals(140, store.getTargetFontScalePercent(item.packageName))
        assertEquals(FontApplyMode.SYSTEM_EMULATION, store.getTargetFontApplyMode(item.packageName))
        assertEquals(ViewportApplyMode.AUTO, store.getTargetViewportApplyMode(item.packageName))
    }

    @Test
    fun disconnectedXposedPathLeavesPreviouslySavedPackageConfigUnchanged() {
        val store = DpisConfigStore(FakePrefs())
        val item = AppListItem(
            "Example",
            "com.example.app",
            false,
            true,
            null,
            ViewportApplyMode.OFF,
            null,
            FontApplyMode.OFF,
            null,
            true,
            false,
            false,
            null,
        )
        assertTrue(
            store.setTargetViewportSpec(item.packageName, ViewportTargetSpec.relativeScale(80000)),
        )
        val persister = AppConfigEditorPersister(
            AppConfigSaveHandler(),
            { true },
            { false },
            { store },
        )

        val result = persister.persist(
            item,
            EditorDraft.fromItem(item),
            ViewportTargetSpec.relativeScale(120000),
            null,
        )

        assertFalse(result.success)
        assertEquals(
            ViewportTargetSpec.relativeScale(80000),
            store.getTargetViewportSpec(item.packageName),
        )
    }
}
