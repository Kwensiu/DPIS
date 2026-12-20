package io.github.kwensiu.dpis.viewport

import io.github.kwensiu.dpis.hooks.RuntimeOwner

/** One immutable source-to-result decision for a viewport callback. */
data class ViewportResolution(
    @JvmField val state: State,
    @JvmField val packageName: String?,
    @JvmField val source: ViewportSourceSnapshot?,
    @JvmField val resolvedTarget: ViewportTargetSpec,
    @JvmField val owner: RuntimeOwner,
    @JvmField val lane: ViewportLaneResolver.Lane,
    @JvmField val routeGeneration: Long,
    @JvmField val result: ViewportOverride.Result?,
    @JvmField val provenance: String?,
    @JvmField val reason: String?,
    @JvmField val displayEpisode: Long? = null,
) {
    enum class State {
        FRESH_SOURCE,
        ALREADY_APPLIED_RESULT,
        BORROWED_DISPLAY_RESULT,
        PASS_THROUGH,
        NO_DECISION,
    }

    val target: ViewportTargetSpec
        get() = resolvedTarget

    val scope: ViewportLaneResolver.Lane
        get() = lane

    val sourceSignature: String?
        get() = source?.sourceSignature()

    val resultSignature: String?
        get() = result?.let {
            "${it.widthDp}x${it.heightDp}x${it.smallestWidthDp}@${it.densityDpi}"
        }

    val hasDecision: Boolean
        get() = state != State.NO_DECISION && state != State.PASS_THROUGH && resolvedTarget.isEnabled()

    val isPassThrough: Boolean
        get() = state == State.PASS_THROUGH

    val isFreshSource: Boolean
        get() = state == State.FRESH_SOURCE

    val isAlreadyAppliedResult: Boolean
        get() = state == State.ALREADY_APPLIED_RESULT

    val isBorrowedDisplayResult: Boolean
        get() = state == State.BORROWED_DISPLAY_RESULT

    companion object {
        @JvmStatic
        fun freshSource(
            packageName: String?,
            source: ViewportSourceSnapshot,
            target: ViewportTargetSpec,
            owner: RuntimeOwner,
            lane: ViewportLaneResolver.Lane,
            routeGeneration: Long,
            result: ViewportOverride.Result?,
            provenance: String?,
            reason: String?,
            displayEpisode: Long? = null,
        ): ViewportResolution = ViewportResolution(
            State.FRESH_SOURCE,
            packageName,
            source,
            target,
            owner,
            lane,
            routeGeneration,
            result,
            provenance,
            reason,
            displayEpisode,
        )

        @JvmStatic
        fun alreadyAppliedResult(
            packageName: String?,
            source: ViewportSourceSnapshot?,
            target: ViewportTargetSpec,
            owner: RuntimeOwner,
            lane: ViewportLaneResolver.Lane,
            routeGeneration: Long,
            result: ViewportOverride.Result?,
            provenance: String?,
            reason: String?,
        ): ViewportResolution = ViewportResolution(
            State.ALREADY_APPLIED_RESULT,
            packageName,
            source,
            target,
            owner,
            lane,
            routeGeneration,
            result,
            provenance,
            reason,
        )

        @JvmStatic
        fun borrowedDisplayResult(
            packageName: String?,
            source: ViewportSourceSnapshot?,
            target: ViewportTargetSpec,
            owner: RuntimeOwner,
            lane: ViewportLaneResolver.Lane,
            routeGeneration: Long,
            result: ViewportOverride.Result?,
            provenance: String?,
            reason: String?,
        ): ViewportResolution = ViewportResolution(
            State.BORROWED_DISPLAY_RESULT,
            packageName,
            source,
            target,
            owner,
            lane,
            routeGeneration,
            result,
            provenance,
            reason,
        )

        @JvmStatic
        fun passThrough(
            packageName: String? = null,
            owner: RuntimeOwner = RuntimeOwner.NONE,
            lane: ViewportLaneResolver.Lane = ViewportLaneResolver.Lane.UNKNOWN,
            routeGeneration: Long,
            reason: String? = null,
        ): ViewportResolution = ViewportResolution(
            State.PASS_THROUGH,
            packageName,
            null,
            ViewportTargetSpec.off(),
            owner,
            lane,
            routeGeneration,
            null,
            null,
            reason,
        )

        @JvmStatic
        fun none(
            packageName: String? = null,
            owner: RuntimeOwner = RuntimeOwner.NONE,
            lane: ViewportLaneResolver.Lane = ViewportLaneResolver.Lane.UNKNOWN,
            routeGeneration: Long,
            reason: String? = null,
        ): ViewportResolution = ViewportResolution(
            State.NO_DECISION,
            packageName,
            null,
            ViewportTargetSpec.off(),
            owner,
            lane,
            routeGeneration,
            null,
            null,
            reason,
        )
    }
}
