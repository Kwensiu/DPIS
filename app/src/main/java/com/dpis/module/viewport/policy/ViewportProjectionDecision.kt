package com.dpis.module.viewport.policy

import com.dpis.module.hooks.RuntimeOwner
import com.dpis.module.viewport.ViewportSourceSnapshot

/**
 * Decides which result surface may act for one frozen owner and one observed scope.
 * Display ownership and window-local handling are independent capabilities.
 */
object ViewportProjectionDecision {
    data class Result(
        val allowsAppProcessResourceProjection: Boolean,
        val allowsDisplayWindowMetricsOverride: Boolean,
        val allowsDisplayMarkerPublication: Boolean,
        val reason: String,
    )

    @JvmStatic
    fun resolve(owner: RuntimeOwner, scope: String): Result {
        return when (owner) {
            RuntimeOwner.APP_PROCESS -> when (scope) {
                ViewportSourceSnapshot.SCOPE_DISPLAY -> Result(
                    allowsAppProcessResourceProjection = true,
                    allowsDisplayWindowMetricsOverride = true,
                    allowsDisplayMarkerPublication = false,
                    reason = "app_display",
                )
                ViewportSourceSnapshot.SCOPE_WINDOW -> Result(
                    allowsAppProcessResourceProjection = true,
                    allowsDisplayWindowMetricsOverride = false,
                    allowsDisplayMarkerPublication = false,
                    reason = "app_window",
                )
                else -> Result(
                    allowsAppProcessResourceProjection = true,
                    allowsDisplayWindowMetricsOverride = true,
                    allowsDisplayMarkerPublication = false,
                    reason = "app_legacy_scope",
                )
            }
            RuntimeOwner.SYSTEM_SERVER -> when (scope) {
                ViewportSourceSnapshot.SCOPE_WINDOW -> Result(
                    allowsAppProcessResourceProjection = true,
                    allowsDisplayWindowMetricsOverride = false,
                    allowsDisplayMarkerPublication = false,
                    reason = "system_window_local",
                )
                ViewportSourceSnapshot.SCOPE_DISPLAY -> closed("system_display_owned")
                else -> closed("system_unknown_scope")
            }
            RuntimeOwner.NONE -> closed("no_owner")
            RuntimeOwner.UNRESOLVED -> closed("unresolved_owner")
        }
    }

    private fun closed(reason: String): Result = Result(
        allowsAppProcessResourceProjection = false,
        allowsDisplayWindowMetricsOverride = false,
        allowsDisplayMarkerPublication = false,
        reason = reason,
    )
}
