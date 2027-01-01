package io.github.kwensiu.dpis.settings.ui

import android.content.Intent
import io.github.kwensiu.dpis.R
import io.github.kwensiu.dpis.diagnostics.deliverDiagnosticShare
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class CacheShareViewModelTest {
    @Test
    fun rotationDuringCopyDeliversOnlyToTheReplacementAndDoesNotReopenTheChooser() {
        val share = CacheShareViewModel()
        lateinit var complete: (Intent?) -> Unit
        share.resume { error("The old page must not launch a chooser") }
        share.start { complete = it }
        share.pause()

        val launches = mutableListOf<Intent?>()
        share.resume { launches.add(it) }
        assertTrue(share.pending)
        share.start { error("The replacement must not copy the same ZIP again") }
        val prepared = Intent()
        complete(prepared)
        assertFalse(share.pending)
        share.pause()
        share.resume { launches.add(it) }
        assertSame(prepared, launches.single())
        assertFalse(CacheManagementState(loading = false, shareChooserPending = true).fileActionsEnabled)
    }

    @Test
    fun copyCompletedWhilePausedWaitsForTheNextResumedPage() {
        val share = CacheShareViewModel()
        lateinit var complete: (Intent?) -> Unit
        share.resume { error("A paused page cannot share") }
        share.start { complete = it }
        share.pause()
        val prepared = Intent()
        complete(prepared)

        assertTrue(share.pending)
        val launches = mutableListOf<Intent?>()
        share.resume { launches.add(it) }
        assertSame(prepared, launches.single())
        assertFalse(share.pending)
    }

    @Test
    fun failedCopyIsReportedOnceAndAllowsANewShare() {
        val share = CacheShareViewModel()
        val failures = mutableListOf<Int>()
        val launches = mutableListOf<Intent>()
        val deliver: (Intent?) -> Unit = { intent ->
            deliverDiagnosticShare(intent, { failures.add(it) }) { launches.add(it) }
        }
        val retry = Intent()
        lateinit var complete: (Intent?) -> Unit
        share.resume { error("A paused page cannot report a failure") }
        share.start { complete = it }
        share.pause()
        complete(null)
        assertTrue(failures.isEmpty())
        share.resume(deliver)
        assertEquals(listOf(R.string.feedback_diagnostic_share_preparation_failed), failures)
        assertTrue(launches.isEmpty())
        share.pause()
        share.resume(deliver)
        share.start { it(retry) }

        assertEquals(1, failures.size)
        assertSame(retry, launches.single())
        assertFalse(share.pending)
    }
}
