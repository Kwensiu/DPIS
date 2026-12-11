package com.dpis.module.process.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RestartActionStateTest {
    @Test
    fun rotationKeepsRunningGateAndDeliversPendingResultToCurrentListener() {
        val state = RestartActionState()
        val oldListener = TestListener()
        val currentListener = TestListener()

        state.attach(oldListener)
        assertTrue(state.tryStart())
        state.attach(currentListener)
        state.detach(oldListener)
        val firstResult = RestartActionState.Result(10, "completed")
        state.publish(firstResult)

        assertTrue(oldListener.results.isEmpty())
        assertEquals("completed", currentListener.results.single().message)
        assertFalse(state.tryStart())
        val firstAcknowledgement = currentListener.acknowledgement
        firstAcknowledgement?.invoke()
        assertFalse(state.isCurrent(firstResult))

        state.finishAction()
        assertTrue(state.tryStart())
        val identicalResult = RestartActionState.Result(10, "completed")
        state.complete(identicalResult)
        firstAcknowledgement?.invoke()
        assertTrue(state.isCurrent(identicalResult))
        currentListener.acknowledgement?.invoke()
        assertFalse(state.isCurrent(identicalResult))

        assertTrue(state.tryStart())
        state.finishAction()

    }

    @Test
    fun resultCompletedWithoutListenerRemainsAvailableForRecreatedActivity() {
        val state = RestartActionState()
        val result = RestartActionState.Result(11, "background result")

        state.publish(result)
        assertTrue(state.isCurrent(result))

        val recreated = TestListener()
        state.attach(recreated)

        assertEquals(result, recreated.results.single())
        assertFalse(recreated.runningNotification)
    }

    private class TestListener : RestartActionState.Listener {
        val results = mutableListOf<RestartActionState.Result>()
        var acknowledgement: (() -> Unit)? = null
        var runningNotification = false

        override fun onRestartActionRunning() {
            runningNotification = true
        }

        override fun showRestartActionResult(
            result: RestartActionState.Result,
            acknowledge: () -> Unit,
        ) {
            results += result
            acknowledgement = acknowledge
        }
    }
}
