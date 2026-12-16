package io.github.kwensiu.dpis.runtime.font

import io.github.kwensiu.dpis.hooks.ProcessRuntimeSnapshotRegistry
import io.github.kwensiu.dpis.diagnostics.RuntimeHotPathEvents

import java.util.Collections
import java.util.WeakHashMap
import java.util.concurrent.atomic.AtomicInteger

object ResourcesFontScheduler {
    private const val MATCH_TOLERANCE = 0.001f
    private const val MIN_BASE_FONT_SCALE = 0.5f
    private const val MAX_BASE_FONT_SCALE = 2.0f

    private val resourceStates = Collections.synchronizedMap(WeakHashMap<Any, State>())

    // Keyed by packageName|round(targetFactor*1000). Suppression is cleared by
    // event transitions (base<->target observations), not by a time-based TTL.
    private val packageStates = Collections.synchronizedMap(HashMap<String, State>())
    private val stateGeneration = AtomicInteger()
    private val lastObservation = ThreadLocal<Observation?>()
    private val lastSuppression = ThreadLocal<SuppressionCache?>()
    private val lastResolution = ThreadLocal<ResolutionCache?>()

    @JvmStatic
    fun observe(
        packageName: String?,
        evidence: ComposeResourcesFontEvidence.Summary?,
        observedFontScale: Float,
        targetFactor: Float,
        nowMs: Long,
    ) {
        // Package-only observations cannot safely suppress Resources reads.
        // Suppression requires a concrete Resources owner observed from a root.
    }

    @JvmStatic
    fun observe(
        packageName: String?,
        scopeKey: String?,
        resourceScope: Any?,
        evidence: ComposeResourcesFontEvidence.Summary?,
        observedFontScale: Float,
        targetFactor: Float,
        nowMs: Long,
    ) {
        if (packageName.isNullOrBlank() || resourceScope == null || evidence == null) return
        if (!evidence.composeHeavyCurrentRoot) {
            synchronized(resourceStates) {
                val current = resourceStates[resourceScope]
                if (!isTargetSuppression(current, packageName, targetFactor)) {
                    if (current != null) {
                        stateGeneration.incrementAndGet()
                        resourceStates.remove(resourceScope)
                    }
                }
                if (targetFactor > 0f) {
                    val packageKey = packageStateKey(packageName, targetFactor)
                    val packageState = packageStates[packageKey]
                    if (!isTargetSuppression(packageState, packageName, targetFactor)) {
                        if (packageState != null) {
                            stateGeneration.incrementAndGet()
                            packageStates.remove(packageKey)
                        }
                    }
                }
            }
            return
        }
        if (!evidence.resourcesHandled || targetFactor <= 0f || observedFontScale <= 0f) return
        val baseFontScale = observedFontScale / targetFactor
        if (!isValidBaseFontScale(baseFontScale)) return
        val state =
            State.suppressedToBase(packageName, baseFontScale, targetFactor, observedFontScale)
        synchronized(resourceStates) {
            val current = resourceStates[resourceScope]
            if (isTargetSuppression(current, packageName, targetFactor)) return
            val packageState = packageStates[packageStateKey(packageName, targetFactor)]
            if (isTargetSuppression(packageState, packageName, targetFactor)) {
                stateGeneration.incrementAndGet()
                resourceStates[resourceScope] = packageState
                return
            }
            stateGeneration.incrementAndGet()
            resourceStates[resourceScope] = state
            packageStates[packageStateKey(packageName, targetFactor)] = state
        }
    }

    @JvmStatic
    fun observeResourcesFontScale(
        resourceScope: Any?,
        packageName: String?,
        observedFontScale: Float,
        targetFactor: Float,
    ) {
        if (packageName.isNullOrBlank() || resourceScope == null ||
            observedFontScale <= 0f || targetFactor <= 0f
        ) {
            // Baseline count for all invalid calls
            RuntimeHotPathEvents.countRoute("font.scheduler.observe", "invalid_args")
            // Mutually exclusive priority: report first failing condition only
            when {
                packageName.isNullOrBlank() -> RuntimeHotPathEvents.countRoute(
                    "font.scheduler.observe",
                    "invalid_packageName",
                )
                resourceScope == null -> RuntimeHotPathEvents.countRoute(
                    "font.scheduler.observe",
                    "invalid_resourceScope",
                )
                observedFontScale <= 0f -> RuntimeHotPathEvents.countRoute(
                    "font.scheduler.observe",
                    "invalid_observedFontScale",
                )
                targetFactor <= 0f -> RuntimeHotPathEvents.countRoute(
                    "font.scheduler.observe",
                    "invalid_targetFactor",
                )
            }
            return
        }
        val generation = stateGeneration.get()
        val cached = lastObservation.get()
        if (cached != null && cached.matches(
                resourceScope,
                packageName,
                observedFontScale,
                targetFactor,
                generation,
            )
        ) {
            RuntimeHotPathEvents.countRoute("font.scheduler.observe", "fast_path")
            return
        }
        val lockWaitStartNanos = System.nanoTime()
        RuntimeHotPathEvents.countRoute("font.scheduler.observe", "lock_path")
        synchronized(resourceStates) {
            val lockWaitDurationNanos = System.nanoTime() - lockWaitStartNanos
            RuntimeHotPathEvents.recordBodySample(
                packageName,
                "font.scheduler.observe.lock_wait",
                lockWaitDurationNanos,
            )
            val state = resourceStates[resourceScope]
            if (state == null || state.packageName != packageName ||
                !factorsMatch(state.targetFactor, targetFactor)
            ) {
                stateGeneration.incrementAndGet()
                resourceStates[resourceScope] =
                    State.observed(packageName, targetFactor, observedFontScale)
                RuntimeHotPathEvents.countRoute("font.scheduler.observe", "lock_path_updated")
                rememberObservation(resourceScope, packageName, observedFontScale, targetFactor)
                return
            }
            val conflictBase = resolveConflictBaseFontScale(
                state.lastObservedFontScale,
                observedFontScale,
                targetFactor,
            )
            if (conflictBase != null && isValidBaseFontScale(conflictBase)) {
                val suppressed = State.suppressedToTarget(
                    packageName,
                    conflictBase,
                    targetFactor,
                    observedFontScale,
                )
                stateGeneration.incrementAndGet()
                resourceStates[resourceScope] = suppressed
                packageStates[packageStateKey(packageName, targetFactor)] = suppressed
                RuntimeHotPathEvents.countRoute("font.scheduler.observe", "lock_path_updated")
                rememberObservation(resourceScope, packageName, observedFontScale, targetFactor)
                return
            }
            if (factorsMatch(state.lastObservedFontScale, observedFontScale)) {
                RuntimeHotPathEvents.countRoute(
                    "font.scheduler.observe",
                    "lock_path_found_cached",
                )
                rememberObservation(resourceScope, packageName, observedFontScale, targetFactor)
                return
            }
            stateGeneration.incrementAndGet()
            resourceStates[resourceScope] = state.withLastObserved(observedFontScale)
            RuntimeHotPathEvents.countRoute("font.scheduler.observe", "lock_path_updated")
            rememberObservation(resourceScope, packageName, observedFontScale, targetFactor)
        }
    }

    @JvmStatic
    fun maybeSuppressResourcesFont(
        packageName: String?,
        result: FontScaleOverride.Result,
    ): FontScaleOverride.Result = result

    @JvmStatic
    fun maybeSuppressResourcesFont(
        resourceScope: Any?,
        packageName: String?,
        result: FontScaleOverride.Result,
    ): FontScaleOverride.Result = maybeSuppressResourcesFont(
        resourceScope, packageName, result, System.currentTimeMillis(),
    )

    @JvmStatic
    fun maybeSuppressResourcesFont(
        packageName: String?,
        result: FontScaleOverride.Result,
        nowMs: Long,
    ): FontScaleOverride.Result = result

    @JvmStatic
    fun maybeSuppressResourcesFont(
        resourceScope: Any?,
        packageName: String?,
        result: FontScaleOverride.Result,
        nowMs: Long,
    ): FontScaleOverride.Result {
        if (packageName.isNullOrBlank()) return result
        val targetFactor = targetFactor(result)
        val generation = stateGeneration.get()
        val cached = lastSuppression.get()
        if (cached != null && cached.matches(
                resourceScope,
                packageName,
                result,
                targetFactor,
                generation,
            )
        ) {
            return cached.result
        }
        val state = activeState(resourceScope, packageName, targetFactor)
            ?: activePackageState(packageName, targetFactor)
        val resolved = if (state == null) {
            result
        } else {
            FontScaleOverride.Result(
                result.original,
                state.effectiveFontScale,
                result.targetPercent,
                kotlin.math.abs(state.effectiveFontScale - result.original) > FontScaleOverride.EPSILON,
            )
        }
        lastSuppression.set(
            SuppressionCache(resourceScope, packageName, result, targetFactor, generation, resolved),
        )
        return resolved
    }

    @JvmStatic
    fun maybeSuppressMetricsFontScale(packageName: String?, currentFontScale: Float): Float =
        if (currentFontScale > 0f) currentFontScale else 1.0f

    @JvmStatic
    fun maybeSuppressMetricsFontScale(
        resourceScope: Any?,
        packageName: String?,
        currentFontScale: Float,
    ): Float = maybeSuppressMetricsFontScale(
        resourceScope, packageName, currentFontScale, System.currentTimeMillis(),
    )

    @JvmStatic
    fun maybeSuppressMetricsFontScale(
        packageName: String?,
        currentFontScale: Float,
        nowMs: Long,
    ): Float = if (currentFontScale > 0f) currentFontScale else 1.0f

    @JvmStatic
    fun maybeSuppressMetricsFontScale(
        resourceScope: Any?,
        packageName: String?,
        currentFontScale: Float,
        nowMs: Long,
    ): Float = maybeSuppressMetricsFontScale(resourceScope, packageName, currentFontScale, 0f)

    @JvmStatic
    fun maybeSuppressMetricsFontScale(
        resourceScope: Any?,
        packageName: String?,
        currentFontScale: Float,
        targetFactor: Float,
    ): Float {
        val original = if (currentFontScale > 0f) currentFontScale else 1.0f
        if (packageName.isNullOrBlank()) return original
        val state = activeState(resourceScope, packageName, targetFactor)
            ?: activePackageState(packageName, targetFactor)
            ?: return original
        return state.effectiveFontScale
    }

    @JvmStatic
    fun stateVersion(): Int = stateGeneration.get()

    @JvmStatic
    fun cachedResolution(
        resourceScope: Any?,
        packageName: String,
        routeGeneration: Long,
        currentFontScale: Float,
        targetFactor: Float,
    ): FontScaleOverride.Result? {
        val cached = lastResolution.get() ?: return null
        val original = if (currentFontScale > 0f) currentFontScale else 1.0f
        return cached.result.takeIf {
            cached.resourceScope.get() === resourceScope &&
                    cached.packageName == packageName &&
                    cached.routeGeneration == routeGeneration &&
                    cached.originalBits == original.toBits() &&
                    cached.targetFactorBits == targetFactor.toBits() &&
                    cached.stateVersion == stateGeneration.get()
        }
    }

    @JvmStatic
    fun rememberResolution(
        resourceScope: Any,
        packageName: String,
        routeGeneration: Long,
        currentFontScale: Float,
        targetFactor: Float,
        expectedStateVersion: Int,
        result: FontScaleOverride.Result,
    ) {
        if (stateGeneration.get() != expectedStateVersion) return
        val original = if (currentFontScale > 0f) currentFontScale else 1.0f
        lastResolution.set(
            ResolutionCache(
                java.lang.ref.WeakReference(resourceScope),
                packageName,
                routeGeneration,
                original.toBits(),
                targetFactor.toBits(),
                expectedStateVersion,
                result,
            ),
        )
    }

    @JvmStatic
    fun resetForHotReload() {
        stateGeneration.incrementAndGet()
        resourceStates.clear()
        packageStates.clear()
        lastObservation.remove()
        lastSuppression.remove()
        lastResolution.remove()
    }

    @JvmStatic
    fun clearForTest() {
        resourceStates.clear()
        packageStates.clear()
        stateGeneration.set(0)
        lastObservation.remove()
        lastSuppression.remove()
        lastResolution.remove()
        ProcessRuntimeSnapshotRegistry.clearForTest()
    }

    private fun rememberObservation(
        resourceScope: Any,
        packageName: String,
        observedFontScale: Float,
        targetFactor: Float,
    ) {
        lastObservation.set(
            Observation(
                resourceScope,
                packageName,
                observedFontScale.toBits(),
                targetFactor.toBits(),
                stateGeneration.get(),
            ),
        )
    }

    @JvmStatic
    fun isPackageSuppressed(packageName: String?, targetFactor: Float): Boolean =
        activePackageState(packageName, targetFactor) != null

    internal fun hasActiveMetricsSuppression(resourceScope: Any?, packageName: String?): Boolean =
        !packageName.isNullOrBlank() && activeState(resourceScope, packageName, 0f)?.suppressed == true

    @JvmStatic
    fun isPackageTargetSuppressed(packageName: String?, targetFactor: Float): Boolean {
        val state = activePackageState(packageName, targetFactor)
        return isTargetSuppression(state, packageName, targetFactor)
    }

    private fun activeState(resourceScope: Any?, packageName: String, targetFactor: Float): State? {
        if (resourceScope == null) return null
        val state = resourceStates[resourceScope] ?: return null
        if (state.packageName != packageName || !state.suppressed) return null
        if (targetFactor > 0f && !factorsMatch(state.targetFactor, targetFactor)) return null
        return state
    }

    private fun activePackageState(packageName: String?, targetFactor: Float): State? {
        if (packageName.isNullOrBlank() || targetFactor <= 0f) return null
        val state = packageStates[packageStateKey(packageName, targetFactor)] ?: return null
        if (!state.suppressed || state.packageName != packageName) return null
        if (!factorsMatch(state.targetFactor, targetFactor)) return null
        return state
    }

    private fun resolveConflictBaseFontScale(
        previous: Float,
        current: Float,
        targetFactor: Float
    ): Float? {
        if (previous <= 0f || current <= 0f || targetFactor <= 0f || factorsMatch(
                previous,
                current
            )
        ) {
            return null
        }
        if (factorsMatch(previous * targetFactor, current)) return previous
        if (factorsMatch(current * targetFactor, previous)) return current
        return null
    }

    private fun isValidBaseFontScale(baseFontScale: Float): Boolean =
        baseFontScale >= MIN_BASE_FONT_SCALE && baseFontScale <= MAX_BASE_FONT_SCALE

    private fun targetFactor(result: FontScaleOverride.Result): Float =
        if (result.targetPercent == null || result.targetPercent <= 0) {
            0f
        } else {
            result.targetPercent / 100.0f
        }

    private fun factorsMatch(first: Float, second: Float): Boolean =
        first > 0f && second > 0f && kotlin.math.abs(first - second) <= MATCH_TOLERANCE

    private fun isTargetSuppression(
        state: State?,
        packageName: String?,
        targetFactor: Float
    ): Boolean =
        state != null && state.suppressed && state.packageName == packageName &&
                factorsMatch(state.targetFactor, targetFactor) &&
                !factorsMatch(state.effectiveFontScale, state.baseFontScale)

    private fun packageStateKey(packageName: String, targetFactor: Float): String =
        "$packageName|${kotlin.math.round(targetFactor * 1000f).toInt()}"

    private class Observation(
        private val scope: Any,
        private val packageName: String,
        private val observedFontScaleBits: Int,
        private val targetFactorBits: Int,
        private val generation: Int,
    ) {
        fun matches(
            scope: Any,
            packageName: String,
            observedFontScale: Float,
            targetFactor: Float,
            generation: Int,
        ): Boolean =
            this.scope === scope &&
                this.packageName == packageName &&
                observedFontScaleBits == observedFontScale.toBits() &&
                targetFactorBits == targetFactor.toBits() &&
                this.generation == generation
    }
    private class ResolutionCache(
        val resourceScope: java.lang.ref.WeakReference<Any>,
        val packageName: String,
        val routeGeneration: Long,
        val originalBits: Int,
        val targetFactorBits: Int,
        val stateVersion: Int,
        val result: FontScaleOverride.Result,
    )


    private class SuppressionCache(
        private val scope: Any?,
        private val packageName: String,
        private val input: FontScaleOverride.Result,
        private val targetFactor: Float,
        private val generation: Int,
        val result: FontScaleOverride.Result,
    ) {
        fun matches(
            scope: Any?,
            packageName: String,
            input: FontScaleOverride.Result,
            targetFactor: Float,
            generation: Int,
        ): Boolean =
            this.scope === scope &&
                this.packageName == packageName &&
                this.input.original.toBits() == input.original.toBits() &&
                this.input.targetPercent == input.targetPercent &&
                this.targetFactor.toBits() == targetFactor.toBits() &&
                this.generation == generation
    }

    private class State(
        val packageName: String,
        val baseFontScale: Float,
        val effectiveFontScale: Float,
        val targetFactor: Float,
        val lastObservedFontScale: Float,
        val suppressed: Boolean,
    ) {
        fun withLastObserved(observedFontScale: Float) = State(
            packageName,
            baseFontScale,
            effectiveFontScale,
            targetFactor,
            observedFontScale,
            suppressed,
        )

        companion object {
            fun observed(packageName: String, targetFactor: Float, observedFontScale: Float) =
                State(
                    packageName,
                    observedFontScale,
                    observedFontScale,
                    targetFactor,
                    observedFontScale,
                    false,
                )

            fun suppressedToBase(
                packageName: String,
                baseFontScale: Float,
                targetFactor: Float,
                observedFontScale: Float,
            ) = State(
                packageName, baseFontScale, baseFontScale, targetFactor, observedFontScale, true,
            )

            fun suppressedToTarget(
                packageName: String,
                baseFontScale: Float,
                targetFactor: Float,
                observedFontScale: Float,
            ) = State(
                packageName,
                baseFontScale,
                baseFontScale * targetFactor,
                targetFactor,
                observedFontScale,
                true,
            )
        }
    }
}
