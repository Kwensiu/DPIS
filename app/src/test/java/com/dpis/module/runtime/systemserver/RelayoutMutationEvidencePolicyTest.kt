package com.dpis.module.runtime.systemserver

import com.dpis.module.runtime.systemserver.diagnostics.RelayoutMutationEvidencePolicy
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The system_server process can start before the app publishes its diagnostic
 * marker. A relayout that rewrites a window frame is the only evidence that can
 * attribute a window-transition regression, so it must survive that gap without
 * turning every hot callback into a log source.
 */
class RelayoutMutationEvidencePolicyTest {
    @Test
    fun relayoutMutationStagesAreRecordedWhenMarkerIsInvisible() {
        for (stage in listOf(
            RelayoutMutationEvidencePolicy.STAGE_ATTEMPT,
            RelayoutMutationEvidencePolicy.STAGE_RESULT,
        )) {
            assertTrue(
                stage,
                RelayoutMutationEvidencePolicy.shouldEmit(
                    captureAdvertised = false,
                    entryName = "relayout-dispatch",
                    stage = stage,
                ),
            )
        }
    }

    @Test
    fun nonMutationRelayoutStagesStaySilentWhenMarkerIsInvisible() {
        for (stage in listOf("callback_entered", "callback_skipped", "callback_returned")) {
            assertFalse(
                stage,
                RelayoutMutationEvidencePolicy.shouldEmit(
                    captureAdvertised = false,
                    entryName = "relayout-dispatch",
                    stage = stage,
                ),
            )
        }
    }

    @Test
    fun otherEntriesStaySilentWhenMarkerIsInvisible() {
        for (entry in listOf(
            "config-dispatch",
            "activity-start",
            "launch-activity-item",
            "display-policy-layout",
        )) {
            assertFalse(
                entry,
                RelayoutMutationEvidencePolicy.shouldEmit(
                    captureAdvertised = false,
                    entryName = entry,
                    stage = RelayoutMutationEvidencePolicy.STAGE_RESULT,
                ),
            )
        }
    }

    @Test
    fun markerVisibleSessionsKeepExistingCoverage() {
        assertTrue(
            RelayoutMutationEvidencePolicy.shouldEmit(
                captureAdvertised = true,
                entryName = "config-dispatch",
                stage = "callback_entered",
            ),
        )
    }

    /**
     * In system_server the global log switch is itself derived from diagnostic
     * capture state, so honouring it here would reproduce the blindness this
     * rule removes. Volume is bounded by the per-entry log interval instead.
     */
    @Test
    fun relayoutMutationEvidenceIgnoresTheGlobalLogSwitch() {
        assertTrue(
            RelayoutMutationEvidencePolicy.shouldEmit(
                captureAdvertised = false,
                entryName = "relayout-dispatch",
                stage = RelayoutMutationEvidencePolicy.STAGE_RESULT,
            ),
        )
    }

    @Test
    fun onlyMarkerInvisibleSessionsRequireMarkerIndependentEmission() {
        assertTrue(RelayoutMutationEvidencePolicy.requiresMarkerIndependentEmission(false))
        assertFalse(RelayoutMutationEvidencePolicy.requiresMarkerIndependentEmission(true))
    }
}
