package io.github.kwensiu.dpis.process

import io.github.libxposed.service.HotReloadResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HookReloadProgressTest {
    @Test
    fun countsEachTargetOnceAndRetainsARepresentativeFailureReason() {
        val updates = mutableListOf<HookReloadProgressSnapshot>()
        val progress = HookReloadProgress(total = 3, onUpdate = updates::add)
        val unsupported = HookReloadFailure(HookReloadFailure.Reason.UNSUPPORTED, "unsupported detail")

        assertTrue(progress.complete(targetIndex = 0))
        assertTrue(progress.complete(targetIndex = 1, failure = unsupported))
        assertFalse(progress.complete(targetIndex = 1, failure = HookReloadFailure(HookReloadFailure.Reason.REFUSED)))
        assertEquals(
            listOf(
                HookReloadProgressSnapshot(total = 3, completed = 1, unsuccessful = 0, unconfirmed = 2),
                HookReloadProgressSnapshot(
                    total = 3,
                    completed = 2,
                    unsuccessful = 1,
                    unconfirmed = 1,
                    firstFailure = unsupported,
                ),
            ),
            updates,
        )

        val finished = progress.finish()
        assertEquals(unsupported, finished.firstFailure)
        assertEquals("unsupported detail", finished.firstFailure?.detail)
        assertEquals(unsupported.reason, finished.representativeFailureReason)
        assertFalse(progress.complete(targetIndex = 2))
        assertEquals(2, updates.size)
    }

    @Test
    fun mapsFrameworkResponsesToDistinctFailureReasons() {
        assertNull(hookReloadFailure(HotReloadResult.Status.SUCCEEDED, message = null))
        assertEquals(
            HookReloadFailure(HookReloadFailure.Reason.REFUSED),
            hookReloadFailure(HotReloadResult.Status.FAILED, message = null),
        )
        assertEquals(
            HookReloadFailure(HookReloadFailure.Reason.FRAMEWORK_FAILED, detail = "callback detail"),
            hookReloadFailure(HotReloadResult.Status.FAILED, message = "callback detail"),
        )
        assertEquals(
            HookReloadFailure(HookReloadFailure.Reason.UNSUPPORTED, "unsupported detail"),
            hookReloadFailure(HotReloadResult.Status.UNSUPPORTED, message = "unsupported detail"),
        )
        assertEquals(
            HookReloadFailure(HookReloadFailure.Reason.IN_PROGRESS, "in progress detail"),
            hookReloadFailure(HotReloadResult.Status.IN_PROGRESS, message = "in progress detail"),
        )
        assertEquals(
            HookReloadFailure(HookReloadFailure.Reason.PROCESS_DIED, "process died detail"),
            hookReloadFailure(HotReloadResult.Status.PROCESS_DIED, message = "process died detail"),
        )
        assertEquals(
            HookReloadFailure(HookReloadFailure.Reason.REFUSED),
            hookReloadFailure(HotReloadResult.Status.FAILED, message = "  "),
        )
        assertEquals(
            "x".repeat(240),
            hookReloadFailure(HotReloadResult.Status.FAILED, message = "x".repeat(300))?.detail,
        )
        assertEquals(
            HookReloadFailure(HookReloadFailure.Reason.FRAMEWORK_FAILED, "callback detail"),
            hookReloadFailure(HotReloadResult.Status.FAILED, message = "callback detail"),
        )
    }

    @Test
    fun reportsUnconfirmedTargetsWhenNoCallbackFailureWasReceived() {
        val progress = HookReloadProgress(total = 2, onUpdate = {})
        progress.complete(targetIndex = 0)

        assertEquals(
            HookReloadFailure.Reason.UNCONFIRMED,
            progress.finish().representativeFailureReason,
        )
    }
}
