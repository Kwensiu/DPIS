package com.dpis.module.runtime.systemserver.diagnostics

import com.dpis.module.runtime.systemserver.hook.EntryRoute

/**
 * Decides when a relayout mutation result must be emitted even though the
 * system_server process cannot see the app-side diagnostic marker.
 *
 * A marker is published by the app process and is not guaranteed to be visible
 * to an already-running system_server. Without this rule the only evidence that
 * a relayout rewrote a window frame disappears exactly when it is needed, which
 * makes window-transition regressions impossible to attribute.
 */
object RelayoutMutationEvidencePolicy {
    const val STAGE_ATTEMPT = "mutation_attempt"
    const val STAGE_RESULT = "mutation_result"

    @JvmStatic
    fun isRelayoutMutationStage(entryName: String?, stage: String?): Boolean =
        EntryRoute.isRelayoutDispatch(entryName) &&
                (stage == STAGE_ATTEMPT || stage == STAGE_RESULT)

    /**
     * True when this callback stage should be recorded at all. Marker-visible
     * sessions keep their existing coverage; a marker-invisible session records
     * only the relayout mutation stages.
     *
     * The relayout mutation stages deliberately do not consult the global logging
     * switch. In system_server that switch is itself derived from diagnostic
     * capture state, so gating on it reproduces the very blindness this rule
     * exists to remove. Volume stays bounded by [HookLogGate]'s per-entry
     * interval instead.
     */
    @JvmStatic
    fun shouldEmit(
        captureAdvertised: Boolean,
        entryName: String?,
        stage: String?,
    ): Boolean {
        if (captureAdvertised) {
            return true
        }
        return isRelayoutMutationStage(entryName, stage)
    }

    /** True when the emission must bypass the capture-marker gate in HookLog. */
    @JvmStatic
    fun requiresMarkerIndependentEmission(captureAdvertised: Boolean): Boolean = !captureAdvertised
}
