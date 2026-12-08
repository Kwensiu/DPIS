package com.dpis.module.runtime.resources


import com.dpis.module.viewport.ViewportOverride
import com.dpis.module.viewport.ViewportRuntimeMarkerBridge
import com.dpis.module.viewport.ViewportRuntimeRecord
import com.dpis.module.viewport.ViewportSourceSnapshot
import com.dpis.module.viewport.ViewportTargetResolution
import com.dpis.module.viewport.VirtualDisplayOverride
import com.dpis.module.viewport.model.ResourceProjectionDecision
import com.dpis.module.viewport.state.ResourceProjectionRegistry
import com.dpis.module.viewport.state.SettledResourceState
import com.dpis.module.viewport.state.VirtualDisplayState

/** Publishes already-resolved projection results through their existing state owners. */
object ResourceProjectionPublication {
    @JvmStatic
    fun rememberDecision(
        identity: Any?,
        packageName: String?,
        decision: ResourceProjectionDecision,
    ) = ResourceProjectionRegistry.rememberDecision(identity, packageName, decision)

    @JvmStatic
    fun publishDisplayDensity(
        packageName: String?,
        generation: Long,
        densityDpi: Int,
        scope: String?,
    ) = SettledResourceState.recordSettledDisplayDensity(packageName, generation, densityDpi, scope)

    @JvmStatic
    fun publishSettledTarget(
        packageName: String?,
        generation: Long,
        result: ViewportOverride.Result?,
    ) = SettledResourceState.recordSettledTarget(packageName, generation, result)

    @JvmStatic
    fun publishRelativeMarker(
        packageName: String?,
        resolution: ViewportTargetResolution?,
        source: ViewportSourceSnapshot?,
        result: ViewportOverride.Result?,
        windowScoped: Boolean,
    ): Boolean = ViewportRuntimeMarkerBridge.publishRelativeResultIfChanged(
        packageName,
        resolution,
        source,
        result,
        windowScoped,
    )

    @JvmStatic
    fun publishVirtualDisplay(
        packageName: String?,
        resolution: ViewportTargetResolution?,
        source: ViewportSourceSnapshot?,
        result: ViewportOverride.Result?,
        sharedResult: VirtualDisplayOverride.Result?,
        originalSmallestWidthDp: Int,
        targetViewportWidth: Int?,
        generation: Long,
    ) {
        if (sharedResult == null || resolution == null || packageName == null || result == null) return
        val canPublish = VirtualDisplayState.setUnlessDerivedFromTargetConfig(
            packageName,
            resolution.spec,
            sharedResult,
            originalSmallestWidthDp,
            targetViewportWidth,
            generation,
        )
        if (canPublish && resolution.spec.isEnabled && source != null) {
            VirtualDisplayState.publish(
                packageName,
                resolution.spec,
                source,
                result,
                sharedResult,
                ViewportRuntimeRecord.PROVENANCE_APP_PROCESS,
                generation,
            )
        }
    }
}
