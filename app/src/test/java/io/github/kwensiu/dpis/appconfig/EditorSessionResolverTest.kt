package io.github.kwensiu.dpis.appconfig

import io.github.kwensiu.dpis.appconfig.editor.EditorDraft
import io.github.kwensiu.dpis.applist.AppListItem
import io.github.kwensiu.dpis.fonts.runtime.FontApplyMode
import io.github.kwensiu.dpis.viewport.ViewportApplyMode
import io.github.kwensiu.dpis.viewport.ViewportTargetSpec
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class EditorSessionResolverTest {
    @Test
    fun initializesDraftOnlyWhenPackageChanges() {
        val item = app("com.example.app")
        val initialized = checkNotNull(EditorSessionResolver.resolve(item, null, null))
        val current = initialized.draft.withFontInput("130")
        val saved = initialized.savedDraft

        val retained = checkNotNull(EditorSessionResolver.resolve(item, current, saved))

        assertTrue(initialized.initialized)
        assertTrue(!retained.initialized)
        assertSame(current, retained.draft)
        assertSame(saved, retained.savedDraft)
    }

    @Test
    fun findsOnlyTheRequestedPackage() {
        val item = app("com.example.app")

        assertSame(item, EditorSessionResolver.findItem(listOf(item), "com.example.app"))
    }

    private fun app(packageName: String) = AppListItem(
        "Example",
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
}
