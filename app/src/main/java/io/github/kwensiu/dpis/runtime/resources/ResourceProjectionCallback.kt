package io.github.kwensiu.dpis.runtime.resources

import android.content.res.Configuration
import android.util.DisplayMetrics
import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.hooks.HookRuntimePolicy
import io.github.kwensiu.dpis.hooks.RuntimeOwner
import io.github.kwensiu.dpis.hooks.ViewportRouteDecision
import io.github.kwensiu.dpis.runtime.font.FontScaleOverride
import io.github.kwensiu.dpis.viewport.ViewportRuntimeRecord
import io.github.kwensiu.dpis.viewport.ViewportSourceSnapshot
import io.github.kwensiu.dpis.viewport.ViewportTargetResolution

internal class ResourceProjectionCallback(
    val config: Configuration,
    val metrics: DisplayMetrics?,
    val resourceScope: Any?,
    val fontScale: FontScaleOverride.Result,
    val fontScaleApplied: Boolean,
) {
    val originalWidthDp = config.screenWidthDp
    val originalHeightDp = config.screenHeightDp
    val originalSmallestWidthDp = config.smallestScreenWidthDp
    val originalDensityDpi = config.densityDpi
    val originalWidthPixels = metrics?.widthPixels ?: -1
    val originalHeightPixels = metrics?.heightPixels ?: -1
}

internal class ResourceProjectionEnvironment(
    val packageName: String?,
    val store: DpisConfigStore?,
    val policy: HookRuntimePolicy?,
    val runtimeViewport: ViewportRouteDecision?,
    val windowScopedOverride: Boolean?,
    val source: ViewportSourceSnapshot?,
    val resolution: ViewportTargetResolution,
    val systemDisplayRecord: ViewportRuntimeRecord?,
) {
    val owner: RuntimeOwner = runtimeViewport?.owner ?: RuntimeOwner.UNRESOLVED
    val runtimeOwnsViewport: Boolean = owner == RuntimeOwner.SYSTEM_SERVER
}
