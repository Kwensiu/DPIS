package io.github.kwensiu.dpis.viewport.state


import android.content.res.Configuration
import android.util.DisplayMetrics
import io.github.kwensiu.dpis.viewport.model.ConfigurationDensityPolicy
import io.github.kwensiu.dpis.viewport.model.MetricsDensityPolicy
import io.github.kwensiu.dpis.viewport.model.MetricsPixelPolicy
import io.github.kwensiu.dpis.viewport.model.ResourceProjectionDecision
import io.github.kwensiu.dpis.viewport.model.ResourceProjectionScope
import io.github.kwensiu.dpis.viewport.model.ResourceProjectionTarget
import io.github.kwensiu.dpis.viewport.model.ResourceSourceBaseline
import java.lang.ref.ReferenceQueue
import java.lang.ref.WeakReference
import java.util.concurrent.locks.ReentrantReadWriteLock
import kotlin.concurrent.read
import kotlin.concurrent.write

/** Keeps one immutable source baseline for each live resource implementation. */
object ResourceProjectionRegistry {
    private val entries = IdentityWeakMap<Entry>()
    private val decisions = IdentityWeakMap<DecisionEntry>()
    private val managerProjections = IdentityWeakMap<ConfigurationProjectionProvenance>()
    private val episodes = IdentityWeakMap<EpisodeEntry>()

    @JvmStatic
    fun bind(
        identity: Any?,
        packageName: String?,
        generation: Long,
        configuration: Configuration?,
        metrics: DisplayMetrics?,
    ): ResourceSourceBaseline? {
        if (identity == null || packageName.isNullOrBlank() || configuration == null || metrics == null) {
            return null
        }
        val existing = entries[identity]
        if (existing != null && existing.packageName == packageName && existing.generation == generation) {
            return existing.baseline
        }
        val baseline = ResourceSourceBaseline(
            widthDp = configuration.screenWidthDp,
            heightDp = configuration.screenHeightDp,
            smallestWidthDp = configuration.smallestScreenWidthDp,
            configurationDensityDpi = configuration.densityDpi,
            metricsDensityDpi = metrics.densityDpi,
            widthPx = metrics.widthPixels,
            heightPx = metrics.heightPixels,
        )
        if (!isUsable(baseline)) return null
        entries[identity] = Entry(packageName, generation, baseline)
        return baseline
    }

    @JvmStatic
    fun alias(
        aliasIdentity: Any?,
        sourceIdentity: Any?,
        packageName: String?,
        generation: Long,
    ): ResourceSourceBaseline? {
        if (aliasIdentity == null || sourceIdentity == null || packageName.isNullOrBlank()) return null
        val source = entries[sourceIdentity] ?: return null
        if (source.packageName != packageName || source.generation != generation) return null
        entries[aliasIdentity] = source
        return source.baseline
    }

    @JvmStatic
    fun aliasResources(
        resources: Any?,
        sourceIdentity: Any?,
        implementationIdentity: Any?,
        packageName: String?,
        generation: Long,
    ): ResourceSourceBaseline? {
        val baseline = alias(resources, sourceIdentity, packageName, generation)
            ?: return null
        if (implementationIdentity != null) {
            alias(implementationIdentity, sourceIdentity, packageName, generation)
        }
        return baseline
    }

    @JvmStatic
    fun baselineFor(
        identity: Any?,
        packageName: String?,
        generation: Long
    ): ResourceSourceBaseline? {
        if (identity == null || packageName.isNullOrBlank()) return null
        val entry = entries[identity] ?: return null
        return entry.baseline.takeIf {
            entry.packageName == packageName && entry.generation == generation
        }
    }

    @JvmStatic
    fun decisionFor(
        identity: Any?,
        packageName: String?,
        generation: Long,
        scope: ResourceProjectionScope,
        target: ResourceProjectionTarget?,
        configurationDensityPolicy: ConfigurationDensityPolicy,
        metricsDensityPolicy: MetricsDensityPolicy,
        metricsPixelPolicy: MetricsPixelPolicy,
    ): ResourceProjectionDecision {
        val baseline = baselineFor(identity, packageName, generation)
        if (baseline == null || target == null || scope == ResourceProjectionScope.UNKNOWN) {
            return ResourceProjectionDecision.passThrough(
                generation,
                scope,
                "missing_identity_baseline"
            )
        }
        return ResourceProjectionDecision(
            generation = generation,
            scope = scope,
            source = baseline,
            target = target,
            configurationDensityPolicy = configurationDensityPolicy,
            metricsDensityPolicy = metricsDensityPolicy,
            metricsPixelPolicy = metricsPixelPolicy,
            writable = true,
            reason = "bound_identity",
        )
    }

    @JvmStatic
    fun observeScope(
        identity: Any?,
        packageName: String?,
        generation: Long,
        scope: ResourceProjectionScope,
        confirmed: Boolean,
    ): ScopeEpisodeTransition {
        if (identity == null || packageName.isNullOrBlank()) {
            return ScopeEpisodeTransition(
                accepted = false,
                previous = ScopeEpisodeState.UNKNOWN,
                current = ScopeEpisodeState.UNKNOWN,
                episode = null,
                reason = "missing_resource_identity",
            )
        }
        val coordinator = synchronized(episodes) {
            val existing = episodes[identity]
            if (existing != null && existing.packageName == packageName && existing.generation == generation) {
                existing.coordinator
            } else {
                ScopeEpisodeCoordinator().also {
                    episodes[identity] = EpisodeEntry(packageName, generation, it)
                }
            }
        }
        return coordinator.advance(
            when (scope) {
                ResourceProjectionScope.DISPLAY -> ScopeEpisodeState.DISPLAY
                ResourceProjectionScope.WINDOW -> ScopeEpisodeState.WINDOW
                ResourceProjectionScope.UNKNOWN -> ScopeEpisodeState.UNKNOWN
            },
            confirmed,
        )
    }

    /** Returns the current accepted DISPLAY episode without advancing or fabricating state. */
    @JvmStatic
    fun confirmedDisplayEpisodeFor(
        identity: Any?,
        packageName: String?,
        generation: Long,
    ): Long? {
        if (identity == null || packageName.isNullOrBlank()) return null
        return synchronized(episodes) {
            val entry = episodes[identity]
                ?.takeIf { it.packageName == packageName && it.generation == generation }
                ?: return@synchronized null
            val coordinator = entry.coordinator
            synchronized(coordinator) {
                if (coordinator.current() != ScopeEpisodeState.DISPLAY) {
                    null
                } else {
                    coordinator.episodeId()?.takeIf { it > 0L }
                }
            }
        }
    }

    @JvmStatic
    fun rememberDecision(
        identity: Any?,
        packageName: String?,
        decision: ResourceProjectionDecision,
    ) {
        if (identity == null || packageName.isNullOrBlank() || !decision.writable) return
        decisions[identity] = DecisionEntry(packageName, decision)
    }

    @JvmStatic
    fun invalidateDecisionForScopeTransition(
        identity: Any?,
        packageName: String?,
        generation: Long,
        requestedScope: ResourceProjectionScope,
        transition: ScopeEpisodeTransition,
    ): Boolean {
        if (identity == null || packageName.isNullOrBlank()) return false
        val requestedState = when (requestedScope) {
            ResourceProjectionScope.DISPLAY -> ScopeEpisodeState.DISPLAY
            ResourceProjectionScope.WINDOW -> ScopeEpisodeState.WINDOW
            ResourceProjectionScope.UNKNOWN -> ScopeEpisodeState.UNKNOWN
        }
        val refusedTransition = !transition.accepted && transition.current != requestedState
        if (transition.previous == transition.current && !refusedTransition) return false
        synchronized(decisions) {
            val entry = decisions[identity]
            if (entry?.packageName == packageName && entry.decision.generation == generation) {
                decisions.remove(identity)
            }
        }
        return true
    }

    @JvmStatic
    fun decisionForResource(
        resources: Any?,
        implementationIdentity: Any?,
        packageName: String?,
    ): ResourceProjectionDecision? {
        if (resources == null || packageName.isNullOrBlank()) return null
        val direct = decisions[resources]
        if (direct != null && direct.packageName == packageName) return direct.decision
        val entry = implementationIdentity?.let { decisions[it] } ?: return null
        return entry.decision.takeIf { entry.packageName == packageName }
    }

    @JvmStatic
    fun decisionForResource(
        resources: Any?,
        implementationIdentity: Any?,
        packageName: String?,
        generation: Long,
    ): ResourceProjectionDecision? {
        if (resources == null || packageName.isNullOrBlank()) return null
        val direct = decisions[resources]
        if (direct != null && direct.packageName == packageName && direct.decision.generation == generation) {
            return direct.decision
        }
        val entry = implementationIdentity?.let { decisions[it] } ?: return null
        return entry.decision.takeIf {
            entry.packageName == packageName && it.generation == generation
        }
    }

    internal fun rememberManagerProjection(
        implementation: Any,
        projection: ConfigurationProjectionProvenance,
    ) {
        managerProjections[implementation] = projection
    }

    internal fun managerProjectionFor(implementation: Any): ConfigurationProjectionProvenance? =
        managerProjections[implementation]

    @JvmStatic
    fun clearForHotReload() {
        entries.clear()
        decisions.clear()
        managerProjections.clear()
        episodes.clear()
    }


    private fun isUsable(baseline: ResourceSourceBaseline): Boolean {
        if (baseline.widthDp <= 0 || baseline.heightDp <= 0 ||
            baseline.smallestWidthDp <= 0 || baseline.configurationDensityDpi <= 0 ||
            baseline.metricsDensityDpi <= 0 || baseline.widthPx <= 0 || baseline.heightPx <= 0
        ) {
            return false
        }
        val widestLogicalWidth = maxOf(
            logicalExtentDp(baseline.widthPx, baseline.configurationDensityDpi),
            logicalExtentDp(baseline.widthPx, baseline.metricsDensityDpi),
        )
        val tallestLogicalHeight = maxOf(
            logicalExtentDp(baseline.heightPx, baseline.configurationDensityDpi),
            logicalExtentDp(baseline.heightPx, baseline.metricsDensityDpi),
        )
        return baseline.widthDp <= widestLogicalWidth && baseline.heightDp <= tallestLogicalHeight
    }

    private fun logicalExtentDp(pixels: Int, densityDpi: Int): Int =
        (pixels.toLong() * DisplayMetrics.DENSITY_DEFAULT / densityDpi).toInt() + 1

    private class IdentityWeakMap<V> {
        private val queue = ReferenceQueue<Any>()
        private val values = HashMap<IdentityKey, V>()
        private val lock = ReentrantReadWriteLock()

        operator fun get(identity: Any): V? = lock.read {
            return@read values[LookupKey(identity)]
        }

        operator fun set(identity: Any, value: V) = lock.write {
            expunge()
            values.remove(LookupKey(identity))
            values[WeakKey(identity, queue)] = value
        }

        fun remove(identity: Any): V? = lock.write {
            expunge()
            return@write values.remove(LookupKey(identity))
        }

        fun clear() = lock.write {
            values.clear()
            while (queue.poll() != null) {
            }
        }

        private fun expunge() {
            while (true) {
                val collected = queue.poll() as WeakKey? ?: return
                val iterator = values.keys.iterator()
                while (iterator.hasNext()) {
                    if (iterator.next() === collected) {
                        iterator.remove()
                        break
                    }
                }
            }
        }

        private interface IdentityKey {
            val referent: Any?
            val identityHash: Int
        }

        private class LookupKey(override val referent: Any) : IdentityKey {
            override val identityHash = System.identityHashCode(referent)
            override fun hashCode(): Int = identityHash
            override fun equals(other: Any?): Boolean =
                other is IdentityKey && identityHash == other.identityHash && referent === other.referent
        }

        private class WeakKey(
            referent: Any,
            queue: ReferenceQueue<Any>,
        ) : WeakReference<Any>(referent, queue), IdentityKey {
            override val referent: Any? get() = get()
            override val identityHash = System.identityHashCode(referent)
            override fun hashCode(): Int = identityHash
            override fun equals(other: Any?): Boolean =
                other is IdentityKey && identityHash == other.identityHash && referent != null && referent === other.referent
        }
    }

    private data class EpisodeEntry(
        val packageName: String,
        val generation: Long,
        val coordinator: ScopeEpisodeCoordinator,
    )

    private data class DecisionEntry(
        val packageName: String,
        val decision: ResourceProjectionDecision,
    )

    private data class Entry(
        val packageName: String,
        val generation: Long,
        val baseline: ResourceSourceBaseline,
    )
}
