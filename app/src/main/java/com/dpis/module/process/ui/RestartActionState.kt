package com.dpis.module.process.ui

import java.lang.ref.WeakReference
import java.util.concurrent.atomic.AtomicBoolean

internal class RestartActionState {
    class Result(val titleRes: Int, val message: String)

    interface Listener {
        fun onRestartActionRunning()
        fun showRestartActionResult(result: Result, acknowledge: () -> Unit)
    }

    private val lock = Any()
    private var listener = WeakReference<Listener>(null)
    private var running = false
    private var result: Result? = null

    fun attach(next: Listener) {
        val pending: Result?
        val isRunning: Boolean
        synchronized(lock) {
            listener = WeakReference(next)
            pending = result
            isRunning = running
        }
        if (isRunning) next.onRestartActionRunning()
        pending?.let { next.showRestartActionResult(it) { acknowledge(it) } }
    }

    fun detach(current: Listener) {
        synchronized(lock) {
            if (listener.get() === current) listener.clear()
        }
    }

    fun tryStart(): Boolean = synchronized(lock) {
        if (running || result != null || !processRunning.compareAndSet(false, true)) {
            return@synchronized false
        }
        running = true
        true
    }

    fun finishAction() {
        synchronized(lock) {
            if (running) {
                running = false
                processRunning.set(false)
            }
        }
    }


    fun complete(next: Result) {
        val current: Listener?
        synchronized(lock) {
            running = false
            processRunning.set(false)
            result = next
            current = listener.get()
        }
        current?.showRestartActionResult(next) { acknowledge(next) }
    }

    fun publish(next: Result) {
        val current: Listener?
        synchronized(lock) {
            if (result != null) return
            result = next
            current = listener.get()
        }
        current?.showRestartActionResult(next) { acknowledge(next) }
    }

    fun isCurrent(candidate: Result): Boolean = synchronized(lock) { result === candidate }

    private fun acknowledge(candidate: Result) {
        synchronized(lock) {
            if (result === candidate) result = null
        }
    }

    companion object {
        private val processRunning = AtomicBoolean()
    }
}
