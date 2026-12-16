package io.github.kwensiu.dpis.fonts.ui

import io.github.kwensiu.dpis.FakePrefs
import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.fonts.library.store.LibraryStore
import io.github.kwensiu.dpis.fonts.library.store.LibraryStoreFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TypefaceReferenceRollbackTest {
    private val preferences = FakePrefs()
    private val store = DpisConfigStore(preferences, 10)
    private val libraryConfig = LibraryStoreFactory.createFontLibraryConfigStore(store)
    private val references =
        listOf(
            FontReference("com.example.first", "First", "font_first"),
            FontReference("com.example.second", "Second", "font_second"),
            FontReference("com.example.third", "Third", "font_third"),
        )

    @Test
    fun failedClearThatChangesMemoryIsRolledBackAndSynchronized() {
        references.forEach { assertTrue(store.setTargetTypefaceId(it.packageName, it.typefaceId)) }
        preferences.setCommitResultsApplyingBeforeFailure(true, false, true, true)
        val synchronizedPackages = mutableListOf<String>()

        val result =
            forceDeleteReferencedFont(
                references,
                libraryConfig,
                delete = { error("Must not delete the font after a failed reference clear") },
                synchronize = { packages ->
                    synchronizedPackages += packages
                    assertEquals(
                        references.map { it.typefaceId },
                        references.map { store.getTargetTypefaceId(it.packageName) },
                    )
                },
            )

        assertEquals(LibraryStore.DeleteResult.DELETE_FAILED, result)
        assertEquals(references.take(2).map { it.packageName }, synchronizedPackages)
    }

    @Test
    fun firstRestoreFailureStillRestoresLaterReferencesAndReportsFailure() {
        preferences.setCommitResults(false, true, true)

        assertFalse(restoreTypefaceReferences(references, libraryConfig))
        assertNull(store.getTargetTypefaceId(references[0].packageName))
        assertEquals(references[1].typefaceId, store.getTargetTypefaceId(references[1].packageName))
        assertEquals(references[2].typefaceId, store.getTargetTypefaceId(references[2].packageName))
    }

    @Test
    fun failedDeletionSynchronizesAllAffectedPackagesEvenIfRollbackIsIncomplete() {
        references.forEach { assertTrue(store.setTargetTypefaceId(it.packageName, it.typefaceId)) }
        preferences.setCommitResults(true, true, true, false, true, true)
        val synchronizedPackages = mutableListOf<String>()

        val result =
            forceDeleteReferencedFont(
                references,
                libraryConfig,
                delete = { LibraryStore.DeleteResult.DELETE_FAILED },
                synchronize = { packages ->
                    synchronizedPackages += packages
                    assertEquals(
                        listOf(null, references[1].typefaceId, references[2].typefaceId),
                        packages.map(store::getTargetTypefaceId),
                    )
                },
            )

        assertEquals(LibraryStore.DeleteResult.DELETE_FAILED, result)
        assertEquals(references.map { it.packageName }, synchronizedPackages)
    }
}
