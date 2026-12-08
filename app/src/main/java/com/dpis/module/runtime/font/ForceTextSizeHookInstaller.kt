package com.dpis.module.runtime.font

import com.dpis.module.config.DpisConfigStore
import com.dpis.module.fonts.runtime.MutationScheduler
import com.dpis.module.fonts.hookdomain.Arbitration.FontDomainPlan
import com.dpis.module.runtime.hooks.HookBackend
import com.dpis.module.runtime.hooks.HookCapabilities
import com.dpis.module.runtime.hooks.HookCapabilitiesResolver

/** Public compatibility facade for the font hook installation boundary. */
object ForceTextSizeHookInstaller {
    enum class PaintFallbackAction { WRITE, KEEP, OBSERVE }

    class PaintFallbackDecision(
        @JvmField val action: PaintFallbackAction,
        @JvmField val adjustedPx: Float
    )
    @JvmStatic
    fun resetForHotReload() = ForceTextSizeHookRuntime.resetForHotReload()

    @JvmStatic
    fun install(
        xposed: HookBackend,
        packageName: String,
        store: DpisConfigStore?,
        domainPlan: FontDomainPlan?
    ) =
        ForceTextSizeHookRuntime.install(xposed, packageName, store, domainPlan)

    @JvmStatic
    fun install(
        xposed: HookBackend,
        packageName: String,
        store: DpisConfigStore?,
        domainPlan: FontDomainPlan? = null,
        apiCapabilities: HookCapabilities = HookCapabilitiesResolver.fromBackend(xposed)
    ) = ForceTextSizeHookRuntime.install(xposed, packageName, store, domainPlan, apiCapabilities)

    @JvmStatic
    fun shouldForceTextUnitForTest(unit: Int, domainPlan: FontDomainPlan?) =
        ForceTextSizeHookRuntime.shouldForceTextUnitForTest(unit, domainPlan)

    @JvmStatic
    fun resolvePaintFallbackDecisionForTest(
        paint: Any?, incomingPx: Float, currentPx: Float, factor: Float, strongerDomainOwns: Boolean
    ): PaintFallbackDecision {
        val result = ForceTextSizeHookRuntime.resolvePaintFallbackDecisionForTest(
            paint, incomingPx, currentPx, factor, strongerDomainOwns
        )
        val action = when (result.action()) {
            MutationScheduler.Action.APPLY -> PaintFallbackAction.WRITE
            MutationScheduler.Action.KEEP_CURRENT -> PaintFallbackAction.KEEP
            MutationScheduler.Action.PASS_THROUGH,
            MutationScheduler.Action.OBSERVE -> PaintFallbackAction.OBSERVE
        }
        val adjustedPx = if (result.action() == MutationScheduler.Action.OBSERVE
            || result.action() == MutationScheduler.Action.KEEP_CURRENT
            || result.action() == MutationScheduler.Action.PASS_THROUGH
        ) {
            incomingPx
        } else {
            result.targetPx()
        }
        return PaintFallbackDecision(action, adjustedPx)
    }
}
