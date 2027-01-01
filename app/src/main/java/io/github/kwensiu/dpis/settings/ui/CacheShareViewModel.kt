package io.github.kwensiu.dpis.settings.ui

import android.content.Intent
import androidx.lifecycle.ViewModel

/** Main-thread handoff from the cache queue to the currently resumed cache page. */
internal class CacheShareViewModel : ViewModel() {
    private class Prepared(val intent: Intent?)

    private var prepared: Prepared? = null
    private var receiver: ((Intent?) -> Unit)? = null
    var pending = false
        private set

    fun start(prepare: ((Intent?) -> Unit) -> Unit) {
        if (pending) return
        pending = true
        prepare { intent ->
            prepared = Prepared(intent)
            deliverIfReady()
        }
    }

    fun resume(onPrepared: (Intent?) -> Unit) {
        receiver = onPrepared
        deliverIfReady()
    }

    fun pause() {
        receiver = null
    }

    private fun deliverIfReady() {
        val deliver = receiver ?: return
        val result = prepared ?: return
        // The Activity Result launcher owns the request once delivery begins.
        prepared = null
        pending = false
        deliver(result.intent)
    }
}
