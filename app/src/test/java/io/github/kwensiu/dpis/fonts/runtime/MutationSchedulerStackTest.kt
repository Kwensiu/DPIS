package io.github.kwensiu.dpis.fonts.runtime

import io.github.kwensiu.dpis.fonts.runtime.MutationScheduler

import org.junit.Assert.assertEquals
import org.junit.Test

class MutationSchedulerStackTest {
    @Test
    fun withMutationExposesTargetAndRestoresAfterward() {
        MutationScheduler.resetForHotReload()

        val nested = MutationScheduler.withMutation(28.2f, 0.94f) {
            assertEquals(28.2f, MutationScheduler.currentTransactionTarget())
            MutationScheduler.decide(
                28.2f,
                28.2f,
                26.508f,
                0.94f,
                true,
                MutationScheduler.currentTransactionTarget(),
                false,
            )
        }

        assertEquals(MutationScheduler.Action.PASS_THROUGH, nested.action())
        assertEquals(null, MutationScheduler.currentTransactionTarget())
    }

    @Test
    fun withMutationRestoresStackWhenBlockThrows() {
        MutationScheduler.resetForHotReload()

        try {
            MutationScheduler.withMutation(28.2f, 0.94f) {
                error("setter")
            }
        } catch (_: IllegalStateException) {
            // Expected: the stack must still be cleared by finally.
        }

        assertEquals(null, MutationScheduler.currentTransactionTarget())
    }
}
