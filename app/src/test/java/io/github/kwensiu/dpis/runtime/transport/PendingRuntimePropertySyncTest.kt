package io.github.kwensiu.dpis.runtime.transport

import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PendingRuntimePropertySyncTest {
    @Test
    fun launchSyncPublishesWhenNoEditorSaveWasPending() {
        val sync = PendingRuntimePropertySync()
        var writes = 0

        assertNull(sync.syncForLaunch(PACKAGE_NAME, deadline(), ::failureMessage) {
            writes++
            null
        })
        assertEquals(1, writes)
        assertNull(sync.sync(PACKAGE_NAME, deadline(), ::failureMessage) { error("Launch sync did not clear pending") })
    }

    @Test
    fun launchSyncFailureRemainsPendingForRetry() {
        val sync = PendingRuntimePropertySync()

        assertEquals("write failed", sync.syncForLaunch(PACKAGE_NAME, deadline(), ::failureMessage) { "write failed" })
        assertNull(sync.sync(PACKAGE_NAME, deadline(), ::failureMessage) { null })
    }

    @Test
    fun expiredLaunchDeadlineDoesNotWriteAndLeavesTargetPending() {
        val sync = PendingRuntimePropertySync()
        var writes = 0

        assertEquals("timed out", sync.syncForLaunch(
            PACKAGE_NAME,
            System.nanoTime() - 1,
            ::failureMessage,
        ) {
            writes++
            null
        })
        assertEquals(0, writes)
        assertNull(sync.sync(PACKAGE_NAME, deadline(), ::failureMessage) {
            writes++
            null
        })
        assertEquals(1, writes)
    }

    @Test
    fun failedSyncRemainsPendingAndSuccessfulRetryClearsIt() {
        val sync = PendingRuntimePropertySync()
        sync.markPending(PACKAGE_NAME)

        assertEquals("write failed", sync.sync(PACKAGE_NAME, deadline(), ::failureMessage) { "write failed" })
        assertNull(sync.sync(PACKAGE_NAME, deadline(), ::failureMessage) { null })
        assertNull(sync.sync(PACKAGE_NAME, deadline(), ::failureMessage) { error("No pending write") })
    }

    @Test
    fun clearingAnOlderSaveDoesNotDiscardANewerPendingSave() {
        val sync = PendingRuntimePropertySync()
        val olderGeneration = sync.markPending(PACKAGE_NAME)
        sync.markPending(PACKAGE_NAME)
        sync.clearPending(PACKAGE_NAME, olderGeneration)
        var writes = 0

        assertNull(sync.sync(PACKAGE_NAME, deadline(), ::failureMessage) {
            writes++
            null
        })
        assertEquals(1, writes)
    }

    @Test
    fun newSaveWaitsForInFlightWriteAndIsSyncedBeforeLaunchCanProceed() {
        val sync = PendingRuntimePropertySync()
        val oldWriteStarted = CountDownLatch(1)
        val finishOldWrite = CountDownLatch(1)
        val worker = Executors.newSingleThreadExecutor()
        val writes = mutableListOf<String>()
        try {
            sync.markPending(PACKAGE_NAME)
            val backgroundSync = worker.submit<String?> {
                sync.sync(PACKAGE_NAME, deadline(), ::failureMessage) {
                    if (writes.isEmpty()) {
                        oldWriteStarted.countDown()
                        assertTrue(finishOldWrite.await(5, TimeUnit.SECONDS))
                        writes.add("old")
                    } else {
                        writes.add("new")
                    }
                    null
                }
            }
            assertTrue(oldWriteStarted.await(5, TimeUnit.SECONDS))
            sync.markPending(PACKAGE_NAME)
            val shortDeadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(50)
            assertEquals(
                "timed out",
                sync.sync(PACKAGE_NAME, shortDeadline, ::failureMessage) { error("Write already in progress") },
            )
            finishOldWrite.countDown()
            assertNull(backgroundSync.get(5, TimeUnit.SECONDS))
            assertNull(sync.sync(PACKAGE_NAME, deadline(), ::failureMessage) { error("Latest save was synced") })
            assertEquals(listOf("old", "new"), writes)
        } finally {
            finishOldWrite.countDown()
            worker.shutdownNow()
        }
    }

    private fun deadline(): Long = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)

    private fun failureMessage(timedOut: Boolean): String = if (timedOut) "timed out" else "interrupted"

    private companion object {
        const val PACKAGE_NAME = "com.example.app"
    }
}
