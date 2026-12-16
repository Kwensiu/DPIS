package io.github.kwensiu.dpis.viewport

import io.github.kwensiu.dpis.hooks.RuntimeOwner

import io.github.kwensiu.dpis.viewport.policy.ViewportProjectionDecision
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ViewportProjectionDecisionTest {
    @Test
    fun systemDisplayKeepsDisplayOwnershipOutOfAppProcess() {
        val decision = ViewportProjectionDecision.resolve(
            RuntimeOwner.SYSTEM_SERVER,
            ViewportSourceSnapshot.SCOPE_DISPLAY,
        )

        assertFalse(decision.allowsAppProcessResourceProjection)
        assertFalse(decision.allowsDisplayWindowMetricsOverride)
        assertFalse(decision.allowsDisplayMarkerPublication)
    }

    @Test
    fun systemWindowAllowsLocalResourceProjectionWithoutDisplayOverride() {
        val decision = ViewportProjectionDecision.resolve(
            RuntimeOwner.SYSTEM_SERVER,
            ViewportSourceSnapshot.SCOPE_WINDOW,
        )

        assertTrue(decision.allowsAppProcessResourceProjection)
        assertFalse(decision.allowsDisplayWindowMetricsOverride)
        assertFalse(decision.allowsDisplayMarkerPublication)
    }

    @Test
    fun unknownScopeFailsClosed() {
        val decision = ViewportProjectionDecision.resolve(
            RuntimeOwner.SYSTEM_SERVER,
            ViewportSourceSnapshot.SCOPE_UNKNOWN,
        )

        assertFalse(decision.allowsAppProcessResourceProjection)
        assertFalse(decision.allowsDisplayWindowMetricsOverride)
        assertFalse(decision.allowsDisplayMarkerPublication)
    }

    @Test
    fun unresolvedAutoFallbackMayUseAppProcessDisplayProjection() {
        val decision = ViewportProjectionDecision.resolve(
            RuntimeOwner.UNRESOLVED,
            ViewportSourceSnapshot.SCOPE_DISPLAY,
            autoFallbackAllowed = true,
        )

        assertTrue(decision.allowsAppProcessResourceProjection)
        assertTrue(decision.allowsDisplayWindowMetricsOverride)
        assertFalse(decision.allowsDisplayMarkerPublication)
    }

    @Test
    fun unresolvedExplicitSystemRemainsClosed() {
        val decision = ViewportProjectionDecision.resolve(
            RuntimeOwner.UNRESOLVED,
            ViewportSourceSnapshot.SCOPE_DISPLAY,
        )

        assertFalse(decision.allowsAppProcessResourceProjection)
        assertFalse(decision.allowsDisplayWindowMetricsOverride)
    }

    @Test
    fun compatDisplayMayUseAppProcessDisplayProjection() {
        val decision = ViewportProjectionDecision.resolve(
            RuntimeOwner.APP_PROCESS,
            ViewportSourceSnapshot.SCOPE_DISPLAY,
        )

        assertTrue(decision.allowsAppProcessResourceProjection)
        assertTrue(decision.allowsDisplayWindowMetricsOverride)
        assertFalse(decision.allowsDisplayMarkerPublication)
    }
}
