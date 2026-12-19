package io.github.kwensiu.dpis.process

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RestartActionGateTest {
    @Test
    fun differentActionsCanRunTogetherWhileEachActionTypeRemainsSingleFlight() {
        val gate = RestartActionGate()

        assertTrue(gate.tryAcquire(RestartActionGate.Lane.HOOK_RELOAD))
        assertTrue(gate.tryAcquire(RestartActionGate.Lane.PROCESS_ACTION))
        assertFalse(gate.tryAcquire(RestartActionGate.Lane.HOOK_RELOAD))
        assertFalse(gate.tryAcquire(RestartActionGate.Lane.PROCESS_ACTION))

        gate.release(RestartActionGate.Lane.HOOK_RELOAD)
        assertTrue(gate.tryAcquire(RestartActionGate.Lane.HOOK_RELOAD))
        assertFalse(gate.tryAcquire(RestartActionGate.Lane.PROCESS_ACTION))
    }
}
