package io.github.kwensiu.dpis.runtime.font

import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.fonts.runtime.MutationScheduler
import io.github.kwensiu.dpis.fonts.hookdomain.Arbitration.FontDomainPlan
import io.github.kwensiu.dpis.runtime.hooks.HookBackend
import io.github.kwensiu.dpis.runtime.hooks.HookCapabilities
import io.github.kwensiu.dpis.runtime.hooks.HookCapabilitiesResolver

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
