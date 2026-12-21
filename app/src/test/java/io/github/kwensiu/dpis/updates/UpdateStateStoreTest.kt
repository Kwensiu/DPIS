package io.github.kwensiu.dpis.updates

import io.github.kwensiu.dpis.FakePrefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateStateStoreTest {
    @Test
    fun persistsUpdateStateAndAppliesCoordinatorSnapshots() {
        val prefs = FakePrefs()
        val store = UpdateStateStore(prefs)
        store.setLastUpdateCheckTimestamp(1_234L)
        store.setLastUpdateCheckFailed(true)
        store.setLastPromptedUpdateVersionCode(42)

        val running = store.buildCoordinatorState(
            startupCheckInProgress = true,
            downloadInProgress = false,
            downloadCancelRequested = true,
        )
        assertEquals(1_234L, running.lastUpdateCheckTimestampMs)
        assertTrue(running.lastUpdateCheckFailed)
        assertEquals(42, running.lastPromptedUpdateVersionCode)
        assertTrue(running.startupCheckInProgress)
        assertFalse(running.downloadInProgress)
        assertFalse(running.downloadCancelRequested)

        val finished = UpdateCoordinator.State(
            5_678L,
            false,
            99,
            startupCheckInProgress = false,
            downloadInProgress = true,
            downloadCancelRequested = false,
        )
        store.applyStartupCheckState(finished)
        store.applyPromptedVersion(finished)
        assertEquals(5_678L, store.getLastUpdateCheckTimestamp())
        assertFalse(store.wasLastUpdateCheckFailed())
        assertEquals(99, store.getLastPromptedUpdateVersionCode())
    }

    @Test
    fun ignoresMissingCoordinatorSnapshots() {
        val store = UpdateStateStore(FakePrefs())

        store.applyStartupCheckState(null)
        store.applyPromptedVersion(null)

        assertEquals(0L, store.getLastUpdateCheckTimestamp())
        assertFalse(store.wasLastUpdateCheckFailed())
        assertEquals(0, store.getLastPromptedUpdateVersionCode())
    }
}
