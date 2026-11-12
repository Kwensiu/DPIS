package com.dpis.module.viewport.diagnostics

import com.dpis.module.diagnostics.DpisLog
import com.dpis.module.diagnostics.RuntimeHotPathEvents
import com.dpis.module.diagnostics.device.RuntimeTransport
import com.dpis.module.hooks.RuntimeOwner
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
                "source=${observation.sourceSignature}, input=${observation.inputSignature}, " +
                "expected=${observation.expectedSignature}, actual=${observation.actualSignature}, " +
                "writes=${observation.writes}, count=${result.decisionCount}",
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
) {
    fun key(): String = "${packageName}|${generation}|${owner}|${actor}|${scope}"

    fun describe(): String =
        "package=${packageName}, generation=${generation}, owner=${owner}, actor=${actor}, " +
            "scope=${scope}, source=${sourceSignature}, input=${inputSignature}, " +
            "expected=${expectedSignature}, actual=${actualSignature}, writes=${writes}, " +
            "publishesDisplayBaseline=${publishesDisplayBaseline}"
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

    @Synchronized
    fun observe(observation: ViewportAuditObservation): ViewportAuditResult {
        val state = states.getOrPut(observation.key()) { State() }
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
