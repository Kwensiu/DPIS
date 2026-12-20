package io.github.kwensiu.dpis.viewport.policy

import io.github.kwensiu.dpis.viewport.ViewportApplyMode

/**
 * QQ's asynchronous inflater must not pay the compat read-hook cost during startup.
 * Re-evaluate this exception if QQ stops keeping its viewport density in ResourcesImpl.
 */
object QqCompatReadRoutePolicy {
    const val QQ_PACKAGE = "com.tencent.mobileqq"

    @JvmStatic
    fun suppressViewportRead(packageName: String?, resolvedMode: String): Boolean =
        packageName == QQ_PACKAGE && resolvedMode == ViewportApplyMode.COMPAT

    @JvmStatic
    fun shouldIsolateManagerMetrics(
        packageName: String?,
        viewportEnabled: Boolean,
        resourcesHooksEnabled: Boolean,
    ): Boolean = packageName == QQ_PACKAGE && viewportEnabled && resourcesHooksEnabled
}
