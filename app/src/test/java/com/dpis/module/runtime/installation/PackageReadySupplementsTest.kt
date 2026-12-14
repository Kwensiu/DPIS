package com.dpis.module.runtime.installation

import com.dpis.module.fonts.library.store.LibraryStore
import java.io.IOException
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class PackageReadySupplementsTest {
    @Test
    fun unavailableFontLibraryBecomesNoCatalogCandidate() {
        val failure = IOException("font library unavailable")
        var reportedFailure: Exception? = null

        val library =
            openFontLibraryOrNull(
                openFontLibrary = { throw failure },
                onFailure = { reportedFailure = it },
            )

        assertNull(library)
        assertSame(failure, reportedFailure)
    }
}
