package io.github.kwensiu.dpis.updates

import java.util.concurrent.Executor

class ReleaseNotesController(
    private val cacheStore: ReleaseNotesCacheStore,
    private val executor: Executor,
    private val uiDispatcher: UiDispatcher,
    private val fetcher: Fetcher,
    private val clock: Clock,
    private val connectTimeoutMs: Int,
    private val readTimeoutMs: Int,
) {
    fun interface Fetcher {
        @Throws(Exception::class)
        fun fetch(versionName: String?, connectTimeoutMs: Int, readTimeoutMs: Int): String?
    }

    fun interface Clock {
        fun nowMs(): Long
    }

    fun interface UiDispatcher {
        fun post(runnable: Runnable)
    }

    interface Listener {
        fun isAlive(): Boolean

        fun onBody(body: String)

        fun onEmptyBody()

        fun onFailure()
    }

    fun load(versionName: String?, hasEmbeddedReleaseNotes: Boolean, listener: Listener?) {
        if (listener == null) {
            return
        }
        val cachedBody = cacheStore.getValidBody(versionName, clock.nowMs())
        if (cachedBody != null) {
            dispatchCachedBody(cachedBody, hasEmbeddedReleaseNotes, listener)
            return
        }
        executor.execute { fetchAndDispatch(versionName, hasEmbeddedReleaseNotes, listener) }
    }

    private fun dispatchCachedBody(
        cachedBody: String,
        hasEmbeddedReleaseNotes: Boolean,
        listener: Listener,
    ) {
        uiDispatcher.post {
            if (!listener.isAlive()) {
                return@post
            }
            if (cachedBody.trim().isEmpty()) {
                if (!hasEmbeddedReleaseNotes) {
                    listener.onEmptyBody()
                }
            } else {
                listener.onBody(cachedBody)
            }
        }
    }

    private fun fetchAndDispatch(
        versionName: String?,
        hasEmbeddedReleaseNotes: Boolean,
        listener: Listener,
    ) {
        try {
            val body = fetcher.fetch(versionName, connectTimeoutMs, readTimeoutMs)
            if (body == null || body.trim().isEmpty()) {
                cacheStore.put(versionName, "", clock.nowMs())
                dispatchEmptyBody(hasEmbeddedReleaseNotes, listener)
                return
            }
            cacheStore.put(versionName, body, clock.nowMs())
            dispatchBody(body, listener)
        } catch (_: Exception) {
            dispatchFailure(hasEmbeddedReleaseNotes, listener)
        }
    }

    private fun dispatchBody(body: String, listener: Listener) {
        uiDispatcher.post {
            if (listener.isAlive()) {
                listener.onBody(body)
            }
        }
    }

    private fun dispatchEmptyBody(hasEmbeddedReleaseNotes: Boolean, listener: Listener) {
        uiDispatcher.post {
            if (listener.isAlive() && !hasEmbeddedReleaseNotes) {
                listener.onEmptyBody()
            }
        }
    }

    private fun dispatchFailure(hasEmbeddedReleaseNotes: Boolean, listener: Listener) {
        uiDispatcher.post {
            if (listener.isAlive() && !hasEmbeddedReleaseNotes) {
                listener.onFailure()
            }
        }
    }
}
