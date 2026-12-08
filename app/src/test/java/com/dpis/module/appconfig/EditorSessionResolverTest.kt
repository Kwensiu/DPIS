package com.dpis.module.appconfig

import com.dpis.module.appconfig.editor.EditorDraft
import com.dpis.module.applist.AppListItem
import com.dpis.module.fonts.runtime.FontApplyMode
import com.dpis.module.viewport.ViewportApplyMode
import com.dpis.module.viewport.ViewportTargetSpec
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
