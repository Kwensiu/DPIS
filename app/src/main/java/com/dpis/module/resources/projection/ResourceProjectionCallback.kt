package com.dpis.module.resources.projection

import android.content.res.Configuration
import android.util.DisplayMetrics
import com.dpis.module.config.DpisConfigStore
import com.dpis.module.hooks.HookRuntimePolicy
import com.dpis.module.hooks.RuntimeOwner
import com.dpis.module.hooks.ViewportRouteDecision
import com.dpis.module.runtime.font.FontScaleOverride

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
    val deriveCompatTargetLocally: Boolean,
) {
    val owner: RuntimeOwner = runtimeViewport?.owner ?: RuntimeOwner.UNRESOLVED
    val runtimeOwnsViewport: Boolean = owner == RuntimeOwner.SYSTEM_SERVER
}
