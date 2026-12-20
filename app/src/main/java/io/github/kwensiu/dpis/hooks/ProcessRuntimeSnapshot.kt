package io.github.kwensiu.dpis.hooks

import io.github.kwensiu.dpis.fonts.runtime.FontApplyMode
import io.github.kwensiu.dpis.viewport.EffectiveModeResolver
import io.github.kwensiu.dpis.viewport.ViewportApplyMode
import io.github.kwensiu.dpis.viewport.ViewportTargetSpec
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * The immutable route facts shared by app-process hook adapters.
 *
 * Installation and runtime result ownership are deliberately separate:
 * [viewport.owner] describes the current result owner, while
 * [viewport.fallbackAllowed] describes whether the app-process fallback may
 * still act. It stays true only for an unresolved AUTO route; an explicit
 * SYSTEM route waits for proven system ownership.
 */
data class ProcessRuntimeSnapshot(
    val packageName: String,
    val generation: Long,
    val viewport: ViewportRouteDecision,
    val font: FontRouteDecision,
)

data class ViewportRouteDecision(
    val mode: String,
    val targetSpec: ViewportTargetSpec,
    val owner: RuntimeOwner,
    val fallbackAllowed: Boolean,
    val requestedMode: String = mode,
    val autoFallbackAllowed: Boolean = false,
) {
    val mayProbeSystemServerOwnership: Boolean
        get() = mode == ViewportApplyMode.SYSTEM && targetSpec.isRelativeScale

    val appProcessProjectionCandidate: Boolean
        get() = (owner == RuntimeOwner.APP_PROCESS && mode == ViewportApplyMode.COMPAT) ||
                (owner == RuntimeOwner.UNRESOLVED && autoFallbackAllowed)
}

data class FontRouteDecision(
    val mode: String,
    val targetPercent: Int?,
    val configurationOwner: RuntimeOwner,
    val metricsOwner: RuntimeOwner,
) {
    val targetFactor: Float =
        if (targetPercent != null && FontApplyMode.isEnabled(mode)) {
            targetPercent / 100.0f
        } else {
            0f
        }

    val enabled: Boolean = targetFactor > 0f
}

enum class RuntimeOwner {
    NONE,
    SYSTEM_SERVER,
    APP_PROCESS,
    UNRESOLVED,
}

object ProcessRuntimeSnapshotRegistry {
    private val nextGeneration = AtomicLong()
    private val snapshots = ConcurrentHashMap<String, ProcessRuntimeSnapshot>()

    @JvmStatic
    fun install(
        packageName: String?,
        targetSpec: ViewportTargetSpec,
        targetFontPercent: Int?,
        plan: HookExecutionPlan,
        systemViewportOwned: Boolean,
    ): ProcessRuntimeSnapshot? {
        if (packageName.isNullOrBlank()) return null
        val snapshot = ProcessRuntimeSnapshot(
            packageName = packageName,
            generation = nextGeneration.incrementAndGet(),
            viewport = viewportDecision(
                plan.resolvedViewportMode,
                targetSpec,
                systemViewportOwned,
                plan.requestedViewportMode,
                plan.viewportCompatFallbackEnabled,
            ),
            font = fontDecision(
                plan.resolvedFontMode,
                targetFontPercent,
                plan.fontDomainPlan.resourcesFontEnabled,
            ),
        )
        snapshots[packageName] = snapshot
        return snapshot
    }

    @JvmStatic
    fun installLegacy(
        packageName: String?,
        targetSpec: ViewportTargetSpec,
        requestedViewportMode: String?,
        targetFontPercent: Int?,
        requestedFontMode: String?,
        viewportEnabled: Boolean,
        systemHooksEnabled: Boolean,
    ): ProcessRuntimeSnapshot? {
        if (packageName.isNullOrBlank()) return null
        val normalizedRequestedMode = ViewportApplyMode.normalize(requestedViewportMode)
        val viewportMode = if (viewportEnabled) {
            EffectiveModeResolver.resolveViewportMode(requestedViewportMode, systemHooksEnabled)
        } else {
            ViewportApplyMode.OFF
        }
        val fontMode = FontApplyMode.normalize(requestedFontMode)
        // The system-hooks preference flag is not ownership evidence. Legacy has no
        // published system marker at install time, so a SYSTEM result stays unresolved and
        // only an AUTO request may keep the app-process fallback open.
        val systemViewportOwned = false
        val autoFallbackRequested =
            normalizedRequestedMode == ViewportApplyMode.AUTO &&
                    viewportMode == ViewportApplyMode.SYSTEM
        val snapshot = ProcessRuntimeSnapshot(
            packageName = packageName,
            generation = nextGeneration.incrementAndGet(),
            viewport = viewportDecision(
                viewportMode,
                targetSpec,
                systemViewportOwned,
                normalizedRequestedMode,
                autoFallbackRequested,
            ),
            font = fontDecision(
                fontMode,
                targetFontPercent,
                fontMode == FontApplyMode.SYSTEM_EMULATION,
            ),
        )
        snapshots[packageName] = snapshot
        return snapshot
    }

    @JvmStatic
    fun installFontOnly(
        packageName: String?,
        targetPercent: Int?,
        resolvedMode: String?,
    ): ProcessRuntimeSnapshot? {
        if (packageName.isNullOrBlank()) return null
        val snapshot = ProcessRuntimeSnapshot(
            packageName = packageName,
            generation = nextGeneration.incrementAndGet(),
            viewport = viewportDecision(
                ViewportApplyMode.OFF,
                ViewportTargetSpec.off(),
                false,
            ),
            font = fontDecision(
                FontApplyMode.normalize(resolvedMode),
                targetPercent,
                FontApplyMode.SYSTEM_EMULATION == FontApplyMode.normalize(resolvedMode),
            ),
        )
        snapshots[packageName] = snapshot
        return snapshot
    }

    @JvmStatic
    fun forPackage(packageName: String?): ProcessRuntimeSnapshot? =
        packageName?.let(snapshots::get)

    @JvmStatic
    fun appProcessMayApplyConfiguration(
        packageName: String?,
        fallback: Boolean,
        windowScoped: Boolean = false,
    ): Boolean = forPackage(packageName)?.viewport?.let {
        when (it.owner) {
            RuntimeOwner.APP_PROCESS -> true
            RuntimeOwner.UNRESOLVED -> it.fallbackAllowed && fallback
            // system_server owns the display result, not a distinct Activity window.
            RuntimeOwner.SYSTEM_SERVER -> windowScoped
            else -> false
        }
    } ?: fallback

    @JvmStatic
    fun clearForHotReload(packageName: String? = null) {
        if (packageName.isNullOrBlank()) snapshots.clear() else snapshots.remove(packageName)
    }

    @JvmStatic
    fun clearForTest() {
        snapshots.clear()
        nextGeneration.set(0L)
    }

    private fun viewportDecision(
        mode: String,
        targetSpec: ViewportTargetSpec,
        systemViewportOwned: Boolean,
        requestedMode: String = mode,
        autoFallbackAllowed: Boolean = false,
    ): ViewportRouteDecision {
        val normalized = ViewportApplyMode.normalize(mode)
        return when {
            normalized == ViewportApplyMode.OFF || !targetSpec.isEnabled ->
                ViewportRouteDecision(
                    normalized,
                    targetSpec,
                    RuntimeOwner.NONE,
                    false,
                    requestedMode
                )
            normalized == ViewportApplyMode.COMPAT ->
                ViewportRouteDecision(
                    normalized,
                    targetSpec,
                    RuntimeOwner.APP_PROCESS,
                    false,
                    requestedMode
                )
            systemViewportOwned ->
                ViewportRouteDecision(
                    normalized,
                    targetSpec,
                    RuntimeOwner.SYSTEM_SERVER,
                    false,
                    requestedMode
                )

            else -> {
                // Only an unresolved AUTO route keeps the app-process fallback open.
                // An explicit SYSTEM request must wait for proven system ownership.
                val autoRequested =
                    ViewportApplyMode.normalize(requestedMode) == ViewportApplyMode.AUTO
                val unresolvedAutoFallback = autoRequested && autoFallbackAllowed
                ViewportRouteDecision(
                    normalized, targetSpec, RuntimeOwner.UNRESOLVED,
                    unresolvedAutoFallback, requestedMode, unresolvedAutoFallback,
                )
            }
        }
    }

    private fun fontDecision(
        mode: String,
        targetPercent: Int?,
        resourcesMetricsEnabled: Boolean,
    ): FontRouteDecision {
        val normalized = FontApplyMode.normalize(mode)
        if (!FontApplyMode.isEnabled(normalized) || targetPercent == null || targetPercent <= 0) {
            return FontRouteDecision(normalized, targetPercent, RuntimeOwner.NONE, RuntimeOwner.NONE)
        }
        return when (normalized) {
            FontApplyMode.SYSTEM_EMULATION -> FontRouteDecision(
                normalized,
                targetPercent,
                RuntimeOwner.SYSTEM_SERVER,
                if (resourcesMetricsEnabled) RuntimeOwner.APP_PROCESS else RuntimeOwner.SYSTEM_SERVER,
            )
            FontApplyMode.FIELD_REWRITE -> FontRouteDecision(
                normalized,
                targetPercent,
                RuntimeOwner.APP_PROCESS,
                RuntimeOwner.APP_PROCESS,
            )
            else -> FontRouteDecision(normalized, targetPercent, RuntimeOwner.NONE, RuntimeOwner.NONE)
        }
    }
}
