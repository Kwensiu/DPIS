package io.github.kwensiu.dpis.diagnostics.viewport

import io.github.kwensiu.dpis.diagnostics.DpisLog
import io.github.kwensiu.dpis.diagnostics.RuntimeHotPathEvents
import io.github.kwensiu.dpis.diagnostics.device.RuntimeTransport
import io.github.kwensiu.dpis.hooks.RuntimeOwner
import java.util.concurrent.ConcurrentHashMap

/**
 * Classifies viewport transitions without changing the route result.
 *
 * The tracker distinguishes a stable repeated decision from a compounded projection so a
 * diagnostic capture can report semantic violations without logging every getter call.
 */
object ViewportRuntimeAudit {
    const val SCOPE_DISPLAY = "DISPLAY"
    const val SCOPE_WINDOW = "WINDOW"
    const val SCOPE_UNKNOWN = "UNKNOWN"
    const val PLANE_SYSTEM_SERVER = "system_server"
    const val PLANE_APP_PROCESS = "app_process"
    const val PLANE_UNKNOWN = "unknown"

    private val tracker = ViewportAuditTracker()

    @JvmStatic
    fun isCaptureActive(): Boolean = RuntimeTransport.isCaptureActive

    @JvmStatic
    fun startTiming(): ViewportAuditStart? {
        if (!RuntimeTransport.isCaptureActive) return null
        return ViewportAuditStart(
            startedAtEpochMs = System.currentTimeMillis(),
            startedAtNanoTime = System.nanoTime(),
        )
    }

    @JvmStatic
    fun finishTiming(start: ViewportAuditStart?): ViewportAuditTiming? {
        if (start == null) return null
        return ViewportAuditTiming(
            startedAtEpochMs = start.startedAtEpochMs,
            durationNs = (System.nanoTime() - start.startedAtNanoTime).coerceAtLeast(0L),
        )
    }

    @JvmStatic
    fun observeIfActive(factory: () -> ViewportAuditObservation): ViewportAuditResult {
        if (!RuntimeTransport.isCaptureActive) {
            return ViewportAuditResult.ignored()
        }
        return observe(factory())
    }

    @JvmStatic
    fun observe(observation: ViewportAuditObservation): ViewportAuditResult {
        if (!RuntimeTransport.isCaptureActive) {
            return ViewportAuditResult.ignored()
        }
        val result = tracker.observe(observation)
        val key = observation.key()
        RuntimeHotPathEvents.countRoute("viewport_audit", result.kind.name)
        RuntimeHotPathEvents.countRouteOnce(
            "viewport_audit",
            result.kind.name,
            key,
            "package=${observation.packageName}, generation=${observation.generation}, " +
                "owner=${observation.owner}, actor=${observation.actor}, scope=${observation.scope}, " +
                "plane=${observation.plane}, entry=${observation.entryName ?: "unknown"}, " +
                "scopeIdentity=${observation.scopeIdentity}, " +
                "source=${observation.sourceSignature}, input=${observation.inputSignature}, " +
                "expected=${observation.expectedSignature}, actual=${observation.actualSignature}, " +
                "writes=${observation.writes}, before=${observation.beforeSignature ?: "unknown"}, " +
                "after=${observation.afterSignature ?: "unknown"}, " +
                "changedFields=${observation.changedFields.ifBlank { "none" }}, " +
                "generationSource=${observation.generationSource}, count=${result.decisionCount}",
        )
        if (observation.writes &&
            observation.timing != null &&
            (result.kind == ViewportAuditKind.APPLIED ||
                result.kind == ViewportAuditKind.SYSTEM_RESULT_CONSUMED)
        ) {
            val timing = observation.timing
            RuntimeHotPathEvents.event(
                observation.packageName,
                "viewport",
                "viewport_effect",
                "effect_applied",
                "kind=${result.kind}, generation=${observation.generation}, " +
                    "owner=${observation.owner}, actor=${observation.actor}, scope=${observation.scope}, " +
                    "consumesSystemResult=${observation.consumesSystemResult}, " +
                    "startedAtEpochMs=${timing.startedAtEpochMs}, " +
                    "finishedAtEpochMs=${timing.finishedAtEpochMs}, durationUs=${timing.durationUs}, " +
                    "source=${observation.sourceSignature}, expected=${observation.expectedSignature}, " +
                    "actual=${observation.actualSignature}",
            )
        }
        if (result.kind.isViolation) {
            DpisLog.e(
                "DPIS_VIEWPORT_AUDIT kind=${result.kind}, ${observation.describe()}, " +
                    "previousOutput=${result.previousOutputSignature}",
                null,
            )
        }
        return result
    }

    @JvmStatic
    fun resetForTest() {
        tracker.reset()
    }

    @JvmStatic
    fun resetForHotReload() {
        tracker.reset()
    }

    private val lastScopeByGeneration = java.util.concurrent.ConcurrentHashMap<String, String>()

    /**
     * Records a scope flip when one generation changes scope between callbacks.
     *
     * Observation only: it never changes a projection decision. The scope is expected
     * to be resolved once per process generation, so a change here is evidence that a
     * callback re-derived it.
     */
    @JvmStatic
    fun observeScope(
        packageName: String?,
        generation: Long,
        scope: String,
    ) {
        if (packageName.isNullOrBlank() || scope == SCOPE_UNKNOWN) return
        // Count every observation so the ratio proves the probe ran at all.
        RuntimeHotPathEvents.countRoute("viewport_audit", "SCOPE_OBSERVED")
        val key = "$packageName|$generation"
        val previous = lastScopeByGeneration.put(key, scope)
        if (previous == null) {
            RuntimeHotPathEvents.countRoute("viewport_audit", "SCOPE_FIRST")
            return
        }
        if (previous == scope) return
        RuntimeHotPathEvents.countRoute("viewport_audit", ViewportAuditKind.SCOPE_FLIP.name)
        RuntimeHotPathEvents.countRouteOnce(
            "viewport_audit",
            ViewportAuditKind.SCOPE_FLIP.name,
            "$key|$previous->$scope",
            "package=$packageName, generation=$generation, previous=$previous, current=$scope",
        )
    }

    @JvmStatic
    fun signature(
        widthDp: Int,
        heightDp: Int,
        smallestWidthDp: Int,
        densityDpi: Int,
        scope: String,
    ): String = "${widthDp},${heightDp},${smallestWidthDp},${densityDpi},${scope}"
}

enum class ViewportAuditKind(val isViolation: Boolean) {
    APPLIED(false),
    SYSTEM_RESULT_CONSUMED(false),
    STABLE_REUSE(false),
    STABLE_REWRITE(false),
    MISSING_PROJECTION(true),
    COMPOUNDED_PROJECTION(true),
    SHADOW_MISMATCH(true),
    OWNER_CONFLICT(true),
    SCOPE_MISMATCH(true),

    /**
     * One process generation alternated between display and window scope.
     *
     * Two resource identities in the same process legitimately describe different
     * rectangles, but the scope must stay fixed per identity within one generation.
     * A flip means a callback re-derived the scope from the object it was about to
     * write, which is the loop that made a projection overwrite its own input.
     */
    SCOPE_FLIP(true),
}

data class ViewportAuditStart(
    val startedAtEpochMs: Long,
    val startedAtNanoTime: Long,
)

data class ViewportAuditTiming(
    val startedAtEpochMs: Long,
    val durationNs: Long,
) {
    val durationUs: Long get() = durationNs / 1_000L
    val finishedAtEpochMs: Long get() = startedAtEpochMs + (durationNs / 1_000_000L)
}

data class ViewportAuditObservation(
    val packageName: String,
    val generation: Long,
    val owner: RuntimeOwner,
    val actor: RuntimeOwner,
    val scope: String,
    val sourceSignature: String,
    val inputSignature: String,
    val expectedSignature: String,
    val actualSignature: String,
    val writes: Boolean,
    val publishesDisplayBaseline: Boolean = false,
    val timing: ViewportAuditTiming? = null,
    val consumesSystemResult: Boolean = false,
    val entryName: String? = null,
    val plane: String = ViewportRuntimeAudit.PLANE_UNKNOWN,
    val scopeIdentity: String = "unknown",
    val beforeSignature: String? = null,
    val afterSignature: String? = null,
    val changedFields: String = "",
    val generationSource: String = "unknown",
) {
    fun key(): String = "${packageName}|${generation}|${owner}|${actor}|${scope}|" +
        "${plane}|${entryName.orEmpty()}|${scopeIdentity}"

    fun describe(): String =
        "package=${packageName}, generation=${generation}, owner=${owner}, actor=${actor}, " +
            "scope=${scope}, plane=${plane}, entry=${entryName ?: "unknown"}, " +
            "scopeIdentity=${scopeIdentity}, source=${sourceSignature}, input=${inputSignature}, " +
            "expected=${expectedSignature}, actual=${actualSignature}, writes=${writes}, " +
            "publishesDisplayBaseline=${publishesDisplayBaseline}, " +
            "before=${beforeSignature ?: "unknown"}, after=${afterSignature ?: "unknown"}, " +
            "changedFields=${changedFields.ifBlank { "none" }}, generationSource=${generationSource}"
}

data class ViewportAuditResult(
    val kind: ViewportAuditKind,
    val decisionCount: Long,
    val stableCount: Long,
    val writeCount: Long,
    val previousOutputSignature: String?,
) {
    companion object {
        fun ignored() = ViewportAuditResult(
            kind = ViewportAuditKind.APPLIED,
            decisionCount = 0L,
            stableCount = 0L,
            writeCount = 0L,
            previousOutputSignature = null,
        )
    }
}

/** Pure stateful classifier used by the runtime facade and JVM behavior tests. */
class ViewportAuditTracker {
    private val states = ConcurrentHashMap<String, State>()

    fun observe(observation: ViewportAuditObservation): ViewportAuditResult {
        val state = states.computeIfAbsent(observation.key()) { State() }
        synchronized(state) {
            val previousOutput = state.lastOutputSignature
            val kind = classify(observation, previousOutput)
            state.decisionCount += 1L
            if (kind == ViewportAuditKind.STABLE_REUSE || kind == ViewportAuditKind.STABLE_REWRITE) {
                state.stableCount += 1L
            }
            if (observation.writes) {
                state.writeCount += 1L
            }
            state.lastOutputSignature = observation.actualSignature
            return ViewportAuditResult(
                kind = kind,
                decisionCount = state.decisionCount,
                stableCount = state.stableCount,
                writeCount = state.writeCount,
                previousOutputSignature = previousOutput,
            )
        }
    }

    fun reset() {
        states.clear()
    }

    private fun classify(
        observation: ViewportAuditObservation,
        previousOutputSignature: String?,
    ): ViewportAuditKind {
        if (observation.consumesSystemResult &&
            observation.owner == RuntimeOwner.SYSTEM_SERVER &&
            observation.actor == RuntimeOwner.APP_PROCESS &&
            observation.writes
        ) {
            return if (previousOutputSignature == observation.actualSignature) {
                ViewportAuditKind.STABLE_REWRITE
            } else {
                ViewportAuditKind.SYSTEM_RESULT_CONSUMED
            }
        }
        if (observation.owner == RuntimeOwner.SYSTEM_SERVER &&
            observation.actor == RuntimeOwner.APP_PROCESS &&
            observation.writes
        ) {
            return ViewportAuditKind.OWNER_CONFLICT
        }
        if (observation.scope == ViewportRuntimeAudit.SCOPE_WINDOW &&
            observation.publishesDisplayBaseline
        ) {
            return ViewportAuditKind.SCOPE_MISMATCH
        }
        if (observation.expectedSignature != observation.actualSignature) {
            if (observation.actualSignature == observation.sourceSignature) {
                return ViewportAuditKind.MISSING_PROJECTION
            }
            if (previousOutputSignature != null &&
                observation.inputSignature == previousOutputSignature
            ) {
                return ViewportAuditKind.COMPOUNDED_PROJECTION
            }
            return ViewportAuditKind.SHADOW_MISMATCH
        }
        if (previousOutputSignature == observation.actualSignature) {
            return if (observation.writes) {
                ViewportAuditKind.STABLE_REWRITE
            } else {
                ViewportAuditKind.STABLE_REUSE
            }
        }
        return ViewportAuditKind.APPLIED
    }

    private data class State(
        var lastOutputSignature: String? = null,
        var decisionCount: Long = 0L,
        var stableCount: Long = 0L,
        var writeCount: Long = 0L,
    )
}
