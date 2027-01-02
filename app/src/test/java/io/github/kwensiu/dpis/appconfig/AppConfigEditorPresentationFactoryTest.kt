package io.github.kwensiu.dpis.appconfig

import io.github.kwensiu.dpis.appconfig.editor.AppConfigEditorChip
import io.github.kwensiu.dpis.appconfig.editor.AppConfigEditorSession

import io.github.kwensiu.dpis.appconfig.editor.EditorDraft
import io.github.kwensiu.dpis.appconfig.editor.EditorPresentation
import io.github.kwensiu.dpis.appconfig.editor.EditorPresentationFactory
import io.github.kwensiu.dpis.applist.AppListItem
import io.github.kwensiu.dpis.fonts.runtime.FontApplyMode
import io.github.kwensiu.dpis.templates.TemplateConfigValueAdapters
import io.github.kwensiu.dpis.viewport.ViewportApplyMode
import io.github.kwensiu.dpis.viewport.ViewportTargetSpec
import io.github.kwensiu.dpis.viewport.ViewportTargetType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import io.github.kwensiu.dpis.ui.ConfigEditorDestination

class AppConfigEditorPresentationFactoryTest {
    @Test
    fun createsCleanStateWhenDraftMatchesSavedDraft() {
        val draft = draft("com.example.app", "125")
        val actions = actions()

        val state = presentation(draft, draft, actions)

        assertFalse(state.dirty)
        assertEquals(AppConfigEditorChip.NONE, state.chip)
        assertSame(actions, state.actions)
        assertTrue(state.saveEnabled)
    }

    @Test
    fun marksStateDirtyWhenDraftDiffersFromSavedDraft() {
        val draft = draft("com.example.app", "125")
        val saved = draft("com.example.app", "100")

        val state = presentation(draft, saved, actions())

        assertTrue(state.dirty)
        assertEquals(AppConfigEditorChip.UNSAVED, state.chip)
    }

    @Test
    fun reportsViewportFontAndWechatPresentationFlags() {
        val relative = EditorPresentationFactory.create(
            app("Example", "com.example.app"),
            null,
            draft("com.example.app", "125"),
            null,
            null,
            draft("com.example.app", "125"),
            false,
            true,
            setOf("android.widget.TextView"),
            null,
            actions(),
        )
        assertEquals("", relative.versionName)
        assertEquals("", relative.typefaceSelectorText)
        assertEquals("", relative.hookChainText)
        assertEquals(ConfigEditorDestination.MAIN, relative.destination)
        assertFalse(relative.usesAbsoluteViewport())
        assertTrue(relative.usesSystemFontMode())
        assertFalse(relative.showsWechatDpi())
        assertTrue(relative.isDpisEnabled)
        assertTrue(relative.isScopeSelected)
        assertTrue(relative.saveEnabled)

        val absoluteDraft = EditorDraft(
            "com.example.app",
            "360",
            "100",
            "360",
            ViewportTargetType.ABSOLUTE_DP,
            "125",
            FontApplyMode.FIELD_REWRITE,
            null,
            null,
            ViewportApplyMode.OFF,
            false,
            false,
            "",
            true,
            true,
        )
        val absolute = presentation(absoluteDraft, absoluteDraft, actions())
        assertTrue(absolute.usesAbsoluteViewport())
        assertFalse(absolute.usesSystemFontMode())

        val wechat = presentation(
            draft(WechatDpiConfig.PACKAGE_NAME, "125").withWechatDpiInput("360"),
            draft(WechatDpiConfig.PACKAGE_NAME, "125").withWechatDpiInput("360"),
            actions(),
        )
        assertTrue(wechat.showsWechatDpi())
        assertTrue(wechat.wechatDpiInputValid)

        val invalidWechat = presentation(
            draft(WechatDpiConfig.PACKAGE_NAME, "125").withWechatDpiInput("nope"),
            draft(WechatDpiConfig.PACKAGE_NAME, "125"),
            actions(),
        )
        assertFalse(invalidWechat.wechatDpiInputValid)
        assertFalse(invalidWechat.saveEnabled)
    }

    @Test
    fun mapsPrefillSessionToPrefillChipInsteadOfUnsaved() {
        val item = app("Example", "com.example.app")
        val session = AppConfigEditorSession.open(
            item,
            false,
            TemplateConfigValueAdapters.fromViewportTargetSpec(
                ViewportTargetSpec.relativeScale(87500),
                ViewportApplyMode.AUTO,
                125,
                FontApplyMode.FIELD_REWRITE,
                "serif",
                "resources_font",
            ),
        )

        val state = EditorPresentationFactory.create(
            item,
            "1.2.3",
            session.draft,
            "默认",
            "Hook",
            session.persistedBaseline,
            false,
            true,
            setOf("android.widget.TextView"),
            ConfigEditorDestination.MAIN,
            actions(),
            session,
        )

        assertEquals(AppConfigEditorChip.PREFILL, state.chip)
        assertFalse(state.dirty)
    }

    private companion object {
        fun presentation(
            draft: EditorDraft,
            savedDraft: EditorDraft,
            actions: EditorPresentation.Actions,
        ) = EditorPresentationFactory.create(
            app("Example", draft.packageName),
            "1.2.3",
            draft,
            "默认",
            "Hook",
            savedDraft,
            false,
            true,
            setOf("android.widget.TextView"),
            ConfigEditorDestination.MAIN,
            actions,
        )

        fun draft(packageName: String, viewportInput: String) = EditorDraft(
            packageName,
            viewportInput,
            viewportInput,
            "",
            "relative_scale",
            "100",
            FontApplyMode.SYSTEM_EMULATION,
            null,
            null,
            ViewportApplyMode.OFF,
            false,
            false,
            "",
            true,
            true,
        )

        fun app(label: String, packageName: String) = AppListItem(
            label,
            packageName,
            true,
            true,
            null,
            null,
            ViewportApplyMode.OFF,
            null,
            ViewportTargetSpec.off(),
            null,
            FontApplyMode.OFF,
            null,
            false,
            null,
            true,
            false,
            true,
            false,
            false,
            null,
        )

        fun actions() = object : EditorPresentation.Actions {
            override fun updateViewportInput(value: String) {}
            override fun changeViewportMode(targetType: String) {}
            override fun updateFontInput(value: String) {}
            override fun changeFontMode(mode: String) {}
            override fun updateWechatDpiInput(value: String) {}
            override fun showWechatDpiHelp() {}
            override fun updateTypeface(typefaceId: String) {}
            override fun updateHookChain(
                rawDomains: String,
                resetDomains: Boolean,
                viewportApplyMode: String,
                resetViewportApplyMode: Boolean,
            ) {}
            override fun navigate(destination: ConfigEditorDestination) {}
            override fun reset() {}
            override fun toggleScope() {}
            override fun toggleDpisEnabled() {}
            override fun startProcess() {}
            override fun restartProcess() {}
            override fun stopProcess() {}
            override val startFeedbackDiagnostic = null
            override fun save() {}
            override fun close() {}
        }
    }
}
