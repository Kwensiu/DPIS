package io.github.kwensiu.dpis.fonts.runtime

import org.junit.Assert.assertEquals
import org.junit.Test

class MutationSchedulerTest {
    @Test
    fun keepsCurrentTargetWhenIncomingValueIsTheUnscaledBase() {
        val decision = MutationScheduler.decide(18f, 16.74f, 16.74f, 0.93f, false)

        assertEquals(MutationScheduler.Action.KEEP_CURRENT, decision.action())
    }

    @Test
    fun appliesNewTargetAfterExternalDrift() {
        val decision = MutationScheduler.decide(18f, 18f, 16.74f, 0.93f, false)

        assertEquals(MutationScheduler.Action.APPLY, decision.action())
        assertEquals(16.74f, decision.targetPx(), 0.0001f)
    }

    @Test
    fun observesWhenStrongerDomainOwnsTheMutation() {
        val decision = MutationScheduler.decide(18f, 16.74f, 16.74f, 0.93f, true)

        assertEquals(MutationScheduler.Action.OBSERVE, decision.action())
    }

    @Test
    fun transactionTargetPassesThroughBeforeStrongerOwner() {
        val decision = MutationScheduler.decide(28.2f, 28.2f, 26.508f, 0.94f, true, 28.2f, false)

        assertEquals(MutationScheduler.Action.PASS_THROUGH, decision.action())
        assertEquals(0f, decision.targetPx(), 0.0001f)
    }

    @Test
    fun alreadyAppliedTargetKeepsCurrentValue() {
        val decision = MutationScheduler.decide(28.2f, 28.2f, 26.508f, 0.94f, false, null, true)

        assertEquals(MutationScheduler.Action.KEEP_CURRENT, decision.action())
    }

    @Test
    fun independentIncomingStillAppliesScaledTarget() {
        val decision = MutationScheduler.decide(30f, 30f, 28.2f, 0.94f, false, null, false)

        assertEquals(MutationScheduler.Action.APPLY, decision.action())
        assertEquals(28.2f, decision.targetPx(), 0.0001f)
    }

    @Test
    fun differentObjectMatchingAnotherViewsTargetStillApplies() {
        val decision = MutationScheduler.decide(28.2f, 28.2f, 26.508f, 0.94f, false, null, false)

        assertEquals(MutationScheduler.Action.APPLY, decision.action())
        assertEquals(26.508f, decision.targetPx(), 0.0001f)
    }

    @Test
    fun javaCallersUseActionAndTargetPxMethods() {
        val decision = MutationScheduler.decide(18f, 18f, 16.74f, 0.93f, false)
        assertEquals(MutationScheduler.Action.APPLY, decision.action())
        assertEquals(16.74f, decision.targetPx(), 0.0001f)

        val decideCount = MutationScheduler::class.java.declaredMethods.count { it.name == "decide" }
        assertEquals(2, decideCount)
    }
}
