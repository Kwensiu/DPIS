package io.github.kwensiu.dpis.process

import java.util.concurrent.atomic.AtomicBoolean

internal class RestartActionGate {
    enum class Lane {
        HOOK_RELOAD,
        PROCESS_ACTION,
    }

    private val hookReloadRunning = AtomicBoolean()
    private val processActionRunning = AtomicBoolean()

    fun tryAcquire(lane: Lane): Boolean = runningFlag(lane).compareAndSet(false, true)

    fun release(lane: Lane) {
        runningFlag(lane).set(false)
    }

    private fun runningFlag(lane: Lane): AtomicBoolean = when (lane) {
        Lane.HOOK_RELOAD -> hookReloadRunning
        Lane.PROCESS_ACTION -> processActionRunning
    }
}
