package io.github.kwensiu.dpis.runtime.resources


import io.github.kwensiu.dpis.viewport.ViewportOverride
import io.github.kwensiu.dpis.viewport.ViewportRuntimeMarkerBridge
import io.github.kwensiu.dpis.viewport.ViewportRuntimeRecord
import io.github.kwensiu.dpis.viewport.ViewportSourceSnapshot
import io.github.kwensiu.dpis.viewport.ViewportTargetResolution
import io.github.kwensiu.dpis.viewport.VirtualDisplayOverride
import io.github.kwensiu.dpis.viewport.model.ResourceProjectionDecision
import io.github.kwensiu.dpis.viewport.state.ResourceProjectionRegistry
import io.github.kwensiu.dpis.viewport.state.SettledResourceState
import io.github.kwensiu.dpis.viewport.state.VirtualDisplayState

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
