package io.github.kwensiu.dpis.updates

import io.github.kwensiu.dpis.FakePrefs
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicBoolean
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReleaseNotesControllerTest {
    @Test
    fun cacheHitDoesNotFetchRemoteBody() {
        val cacheStore = ReleaseNotesCacheStore(FakePrefs(), 10_000L)
        cacheStore.put("1.7.0", "cached body", 1_000L)
        val fetched = AtomicBoolean(false)
        val listener = RecordingListener()
        val controller = newController(
            cacheStore,
            { _, _, _ ->
                fetched.set(true)
                "remote body"
            },
            { 2_000L },
        )

        controller.load("v1.7.0", false, listener)

        assertEquals("cached body", listener.body)
        assertFalse(fetched.get())
    }

    @Test
    fun emptyRemoteBodyIsCachedAndReportedAsEmpty() {
        val cacheStore = ReleaseNotesCacheStore(FakePrefs(), 10_000L)
        val listener = RecordingListener()
        val controller = newController(cacheStore, { _, _, _ -> "  " }, { 1_000L })

        controller.load("1.7.0", false, listener)

        assertEquals(1, listener.emptyCount)
        assertEquals("", cacheStore.getValidBody("1.7.0", 2_000L))
    }

    @Test
    fun nullRemoteBodyIsCachedAndReportedAsEmpty() {
        val cacheStore = ReleaseNotesCacheStore(FakePrefs(), 10_000L)
        val listener = RecordingListener()
        val controller = newController(cacheStore, { _, _, _ -> null }, { 1_000L })

        controller.load("1.7.0", false, listener)

        assertEquals(1, listener.emptyCount)
        assertEquals("", cacheStore.getValidBody("1.7.0", 2_000L))
    }

    @Test
    fun remoteBodyIsCachedAndDispatched() {
        val cacheStore = ReleaseNotesCacheStore(FakePrefs(), 10_000L)
        val listener = RecordingListener()
        val controller = newController(
            cacheStore,
            { versionName, connectTimeoutMs, readTimeoutMs ->
                assertEquals("1.7.0", versionName)
                assertEquals(1, connectTimeoutMs)
                assertEquals(1, readTimeoutMs)
                "remote body"
            },
            { 1_000L },
        )

        controller.load("1.7.0", false, listener)

        assertEquals("remote body", listener.body)
        assertEquals("remote body", cacheStore.getValidBody("1.7.0", 2_000L))
    }

    @Test
    fun failedFetchReportsFailureOnlyWhenNotesAreNotEmbedded() {
        val fetcher: ReleaseNotesController.Fetcher = { _, _, _ -> throw IllegalStateException("offline") }
        val withoutEmbeddedNotes = RecordingListener()
        newController(ReleaseNotesCacheStore(FakePrefs(), 10_000L), fetcher, { 1_000L })
            .load("1.7.0", false, withoutEmbeddedNotes)
        assertEquals(1, withoutEmbeddedNotes.failureCount)

        val withEmbeddedNotes = RecordingListener()
        newController(ReleaseNotesCacheStore(FakePrefs(), 10_000L), fetcher, { 1_000L })
            .load("1.7.0", true, withEmbeddedNotes)
        assertEquals(0, withEmbeddedNotes.failureCount)
    }

    @Test
    fun nullOrDeadListenerDoesNotReceiveCallbacks() {
        val fetched = AtomicBoolean(false)
        val controller = newController(
            ReleaseNotesCacheStore(FakePrefs(), 10_000L),
            { _, _, _ ->
                fetched.set(true)
                "remote body"
            },
            { 1_000L },
        )

        controller.load("1.7.0", false, null)
        assertFalse(fetched.get())

        val deadListener = RecordingListener(alive = false)
        controller.load("1.7.0", false, deadListener)
        assertTrue(fetched.get())
        assertNull(deadListener.body)
        assertEquals(0, deadListener.emptyCount)
        assertEquals(0, deadListener.failureCount)
    }

    @Test
    fun cachedEmptyBodyDoesNotOverwriteEmbeddedNotes() {
        val cacheStore = ReleaseNotesCacheStore(FakePrefs(), 10_000L)
        cacheStore.put("1.7.0", "", 1_000L)
        val listener = RecordingListener()
        val controller = newController(cacheStore, { _, _, _ -> "remote body" }, { 2_000L })

        controller.load("1.7.0", true, listener)

        assertEquals(0, listener.emptyCount)
        assertEquals(0, listener.failureCount)
        assertNull(listener.body)
    }

    @Test
    fun cachedEmptyBodyIsReportedWithoutEmbeddedNotes() {
        val cacheStore = ReleaseNotesCacheStore(FakePrefs(), 10_000L)
        cacheStore.put("1.7.0", "", 1_000L)
        val listener = RecordingListener()

        newController(cacheStore, { _, _, _ -> "remote body" }, { 2_000L })
            .load("1.7.0", false, listener)

        assertEquals(1, listener.emptyCount)
    }

    @Test
    fun cachedBodyIsNotDispatchedToDeadListener() {
        val cacheStore = ReleaseNotesCacheStore(FakePrefs(), 10_000L)
        cacheStore.put("1.7.0", "cached body", 1_000L)
        val listener = RecordingListener(alive = false)

        newController(cacheStore, { _, _, _ -> "remote body" }, { 2_000L })
            .load("1.7.0", false, listener)

        assertNull(listener.body)
    }

    @Test
    fun emptyRemoteBodyIsSuppressedWhenNotesAreEmbedded() {
        val listener = RecordingListener()

        newController(
            ReleaseNotesCacheStore(FakePrefs(), 10_000L),
            { _, _, _ -> "" },
            { 1_000L },
        ).load("1.7.0", true, listener)

        assertEquals(0, listener.emptyCount)
    }

    @Test
    fun failedFetchIsNotReportedToDeadListener() {
        val listener = RecordingListener(alive = false)

        newController(
            ReleaseNotesCacheStore(FakePrefs(), 10_000L),
            { _, _, _ -> throw IllegalStateException("offline") },
            { 1_000L },
        ).load("1.7.0", false, listener)

        assertEquals(0, listener.failureCount)
    }

    private fun newController(
        cacheStore: ReleaseNotesCacheStore,
        fetcher: ReleaseNotesController.Fetcher,
        clock: ReleaseNotesController.Clock,
    ): ReleaseNotesController = ReleaseNotesController(
        cacheStore,
        Executor { it.run() },
        ReleaseNotesController.UiDispatcher { it.run() },
        fetcher,
        clock,
        1,
        1,
    )

    private class RecordingListener(
        private val alive: Boolean = true,
    ) : ReleaseNotesController.Listener {
        var body: String? = null
        var emptyCount = 0
        var failureCount = 0

        override fun isAlive(): Boolean = alive

        override fun onBody(body: String) {
            this.body = body
        }

        override fun onEmptyBody() {
            emptyCount++
        }

        override fun onFailure() {
            failureCount++
        }
    }
}
