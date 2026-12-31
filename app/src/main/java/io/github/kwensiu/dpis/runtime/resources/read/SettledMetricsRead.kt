package io.github.kwensiu.dpis.runtime.resources.read


import android.content.res.Configuration
import android.util.DisplayMetrics
import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.diagnostics.RuntimeHotPathEvents
import io.github.kwensiu.dpis.diagnostics.device.RuntimeTransport
import io.github.kwensiu.dpis.hooks.HookRuntimePolicy
import io.github.kwensiu.dpis.hooks.ProcessRuntimeSnapshotRegistry
import io.github.kwensiu.dpis.runtime.font.FontScaleOverride
import io.github.kwensiu.dpis.runtime.font.ResourcesFontScheduler
import io.github.kwensiu.dpis.runtime.resources.FontMetricsRead
import io.github.kwensiu.dpis.runtime.resources.AppProcessDensityProjection
import io.github.kwensiu.dpis.viewport.DensityOverride
import io.github.kwensiu.dpis.viewport.ViewportSourceSnapshot
import io.github.kwensiu.dpis.viewport.VirtualDisplayOverride
import io.github.kwensiu.dpis.runtime.resources.impl.ResourcesImplStoredMetrics
import io.github.kwensiu.dpis.viewport.state.VirtualDisplayState
import java.util.concurrent.ConcurrentHashMap

/** Consumes stored metrics before enforcing an authorized settled DISPLAY result. */
internal object SettledMetricsRead {
    private val stored441Observed = ConcurrentHashMap.newKeySet<String>()

    data class Authority(
        val handled: Boolean,
        val enforcementAllowed: Boolean = false,
        val publishedRecord: VirtualDisplayOverride.Result? = null,
    )

    private val noViewport = Authority(handled = false)

    // This route reads and writes Android's actual framework metric field.
    @Suppress("DEPRECATION")
    fun applyPublishedOrStored(
        resourceScope: Any?,
        metrics: DisplayMetrics?,
        config: Configuration?,
        packageName: String?,
        windowScoped: Boolean,
        store: DpisConfigStore? = null,
        viewportHandlingEnabled: Boolean = true,
        metricsTargetFontOverrideEnabled: Boolean = false,
        policy: HookRuntimePolicy? = null,
        viewportScope: String? = null,
    ): Authority {
        // Global system resources and font-only reads cannot consume an app projection.
        if (!viewportHandlingEnabled) return noViewport

        /**
         * Looks up the settled target before entering the Resources read resolver.
         *
         * WHAT IT IS FOR. A generation-stable projection can serve display reads without
         * repeating ownership, marker, lane, and baseline resolution on every getter call.
         *
         * WHY IT IS ONLY A CANDIDATE. The slot stores a target, not callback authority. The
         * viewport gate, store, and resolved DISPLAY/WINDOW/UNKNOWN scope decide whether
         * this particular metrics object may consume it; font scaling is then resolved on the
         * same read path.
         *
         * WHEN TO OVERTURN. Replace this lookup and its compatibility scope checks when every
         * caller supplies one immutable owner/scope context that includes the settled result.
         */
        val fastPath = if (metrics == null) {
            null
        } else {
            val generation = ProcessRuntimeSnapshotRegistry.forPackage(packageName)?.generation
            if (generation == null) {
                null
            } else {
                io.github.kwensiu.dpis.viewport.state.SettledResourceState.settledTargetFor(
                    packageName,
                    generation,
                )
            }
        }
        // ResourcesImpl.mMetrics is authoritative after creation/update. A read callback
        // must consume it instead of deriving a second projection from a stale getter object.
        if (resourceScope != null && metrics != null && fastPath != null) {
            val stored = ResourcesImplStoredMetrics.peek(resourceScope)
            if (stored != null && stored.densityDpi == fastPath.densityDpi) {

                /**
                 * Copies stored metrics onto the getter object.
                 *
                 * WHY THE EQUALITY GUARD EXISTS. QQ calls getDisplayMetrics thousands of times
                 * per second; in the steady state every compared field already holds the stored
                 * value. Unconditional assignment still cost five field writes plus a font-scale
                 * resolution on every call - around 68,000 redundant writes in 35 seconds of
                 * scrolling with nothing changed.
                 *
                 * WHY FIELDS ARE STILL COPIED WHEN THEY DIFFER. The stored mMetrics is
                 * authoritative; this path must repair a getter object that drifted (for example
                 * after the app rewrote its own density) before returning, or the read reports a
                 * value this process never published.
                 *
                 * WHEN TO OVERTURN. Remove the guard if QQ ever relies on same-value writes
                 * producing a visible side effect; keep the copy path for the differing case.
                 */
                val alreadyMatches =
                    metrics.widthPixels == stored.widthPixels &&
                            metrics.heightPixels == stored.heightPixels &&
                            metrics.densityDpi == stored.densityDpi &&
                            metrics.density.toBits() == stored.density.toBits() &&
                            metrics.scaledDensity.toBits() == stored.scaledDensity.toBits()
                // A live getter can alias the stored object. Comparing it to itself
                // cannot detect a density-only write at the settled DPI.
                val liveDensityDrift = metrics === stored && store != null && !windowScoped &&
                        viewportScope == ViewportSourceSnapshot.SCOPE_DISPLAY &&
                        stored.density != DensityOverride.densityFromDpi(fastPath.densityDpi)
                if (alreadyMatches && !liveDensityDrift) {
                    // The steady state: the getter object already carries the stored projection,
                    // so returning without any write or font resolution keeps this read free.
                    return Authority(handled = true)
                }
                val fontScale = resolveFontScale(
                    resourceScope, config, packageName, store, metricsTargetFontOverrideEnabled,
                )
                val density = DensityOverride.densityFromDpi(stored.densityDpi)
                if (stored.density != density || stored.scaledDensity != density * fontScale) {
                    // Keep this owner's pixels; only normalize density and the current font result.
                    writeMetrics(
                        resourceScope, metrics, packageName, stored.densityDpi,
                        displayResult = null, preserveOwnPixels = true, fontScale = fontScale,
                    )
                    // This branch copies the authoritative ResourcesImpl result to a getter object;
                    // preserving owner pixels means copying them from stored mMetrics, not keeping
                    // an empty scratch object supplied by the framework.
                    metrics.widthPixels = stored.widthPixels
                    metrics.heightPixels = stored.heightPixels
                } else {
                    metrics.widthPixels = stored.widthPixels
                    metrics.heightPixels = stored.heightPixels
                    metrics.densityDpi = stored.densityDpi
                    metrics.density = stored.density
                    metrics.scaledDensity = stored.scaledDensity
                }
                return Authority(handled = true)
            }
        }
        /**
         * The density this process has already published, or null when nothing is published.
         *
         * WHAT IT IS FOR. This is the last check before a read returns, and it exists
         * because a callback earlier in the same process can replace or mutate the stored
         * metrics after the projection wrote it. On 2026-11-18 a compat capture showed the
         * stored density at 2.73375 — exactly `1080/400 x 1.0125`, the value QQ derives
         * from its own 400dp design width — while every projection and every post-call
         * re-assert had written 404. The read therefore returned a density this process
         * had not published.
         *
         * WHY IT IS A COMPARISON AND NOT A RESOLUTION. `compat` is defined as an
         * app-process read-time rewrite, so correcting the value here is its contract
         * rather than an extra layer. The check costs one map lookup and a few field
         * comparisons, and it never resolves ownership, marker or lane work.
         *
         * WHEN TO OVERTURN. When no callback can change the stored metrics between the
         * projection and the read, this block becomes dead and should be deleted with the
         * read route itself.
         */
        /**
         * Whether the published display density may be enforced on this callback.
         *
         * WHAT IT IS FOR. The enforcement below must stay off for two callbacks that
         * legitimately carry a different density: a font-only route, which projects
         * scaledDensity without any viewport, and a window-scoped configuration, whose
         * rectangle belongs to one window and must not inherit the display result.
         *
         * WHY BOTH CONDITIONS. Applying the display density to a font-only callback
         * replaces a value nobody asked DPIS to change; applying it to a window-scoped one
         * propagates a display result into an unrelated window, which is the invariant
         * `ViewportConfigurationScope` exists to protect. Both were observed as test
         * failures on 2026-11-18 before this guard was added.
         *
         * WHY THE STORE IS PART OF IT. Without a configuration store there is no DPIS
         * viewport target for this package, so there is nothing to enforce; a caller that
         * only wants the framework value keeps it.
         *
         * WHEN TO OVERTURN. When font and viewport stop sharing this callback, the
         * font-only half of the guard becomes unnecessary; the window half stays until the
         * display and window scopes stop sharing one metrics object.
         */
        val publishedRecord = if (metrics == null) {
            null
        } else {
            val snapshot = ProcessRuntimeSnapshotRegistry.forPackage(packageName)
            val targetSpec = snapshot?.viewport?.targetSpec
            val generation = snapshot?.generation
            if (packageName != null && targetSpec != null && generation != null) {
                VirtualDisplayState.getForTarget(packageName, targetSpec, null, generation)
            } else {
                null
            }
        }

        /**
         * Allows the settled display density only when this read owns display metrics.
         *
         * WHAT IT IS FOR. The Resources hook supplies an explicit DISPLAY/WINDOW/UNKNOWN
         * scope when available. A settled generation value is display output, so it must not
         * replace a window rectangle or a callback whose scope is unknown. Older callers with
         * no scope evidence may use it only when their configuration matches the published
         * display result.
         *
         * WHY IT ALSO CHECKS THE ROUTE GATES. A settled value can outlive the callback that
         * created it. `viewportHandlingEnabled` and `store` establish that this invocation is
         * still authorized to enforce a configured target; scope alone is not authorization.
         *
         * WHEN TO OVERTURN. When every caller supplies a frozen route context that already
         * includes feature enablement and resolved scope, replace these compatibility gates
         * with that single immutable decision.
         */
        val displayScopeMatches = when (viewportScope) {
            ViewportSourceSnapshot.SCOPE_DISPLAY -> true
            ViewportSourceSnapshot.SCOPE_WINDOW,
            ViewportSourceSnapshot.SCOPE_UNKNOWN -> false

            else -> publishedRecord != null &&
                    (config == null || config.smallestScreenWidthDp == publishedRecord.smallestWidthDp)
        }
        val enforcementAllowed = store != null && displayScopeMatches &&
                (fastPath != null || publishedRecord != null)
        val enforcedDensityDpi = if (!enforcementAllowed) {
            null
        } else {
            (fastPath?.densityDpi ?: publishedRecord?.densityDpi)?.takeIf { it > 0 }
        }
        if (enforcementAllowed && viewportScope == ViewportSourceSnapshot.SCOPE_DISPLAY) {
            val generation = ProcessRuntimeSnapshotRegistry.forPackage(packageName)?.generation
            if (generation != null) {
                io.github.kwensiu.dpis.viewport.state.SettledResourceState.recordSettledDisplayDensity(
                    packageName,
                    generation,
                    enforcedDensityDpi ?: 0,
                    viewportScope,
                )
            }
        }
        if (enforcedDensityDpi != null && metrics != null) {
            apply(
                resourceScope,
                metrics,
                config,
                packageName,
                store,
                enforcedDensityDpi,
                publishedRecord?.takeIf { record ->
                    fastPath == null || (
                            record.widthDp == fastPath.widthDp &&
                                    record.heightDp == fastPath.heightDp &&
                                    record.smallestWidthDp == fastPath.smallestWidthDp &&
                                    record.densityDpi == fastPath.densityDpi
                            )
                },
                preserveOwnPixels = windowScoped,
                metricsTargetFontOverrideEnabled,
                compatRead = AppProcessDensityProjection.isCompatRoute(store, packageName, policy),
            )
            return Authority(handled = true)
        }
        return Authority(false, enforcementAllowed, publishedRecord)
    }

    /**
     * Applies an authorized settled DISPLAY result without resolving it again.
     *
     * WHAT IT IS FOR. Both the first hash fast path and a result published during this callback
     * use the same density, font-suppression, and read-diagnostic behavior. Display pixels are
     * copied only when the metrics do not belong to a borrowed window.
     *
     * WHY IT KEEPS FONT WORK. Resources metrics may carry Compose-suppressed scaledDensity or
     * a configured font target independently of viewport ownership. The same observed font-scale
     * resolver preserves that scheduler decision while pinning density to the settled target.
     *
     * WHEN TO OVERTURN. When font projection no longer shares Resources metrics reads, remove
     * this delegation and let the separate font route own its fields.
     */
    fun apply(
        resourceScope: Any?,
        metrics: DisplayMetrics,
        config: Configuration?,
        packageName: String?,
        store: DpisConfigStore?,
        densityDpi: Int,
        displayResult: VirtualDisplayOverride.Result?,
        preserveOwnPixels: Boolean,
        metricsTargetFontOverrideEnabled: Boolean,
        compatRead: Boolean,
    ) {
        if (densityDpi <= 0) return
        val fontScale = resolveFontScale(
            resourceScope, config, packageName, store, metricsTargetFontOverrideEnabled,
        )
        writeMetrics(
            resourceScope,
            metrics,
            packageName,
            densityDpi,
            displayResult,
            preserveOwnPixels,
            fontScale
        )
    }

    private fun resolveFontScale(
        resourceScope: Any?,
        config: Configuration?,
        packageName: String?,
        store: DpisConfigStore?,
        metricsTargetFontOverrideEnabled: Boolean,
    ): Float {
        val targetFontFactor = FontScaleOverride.targetFactorForResources(
            store, packageName ?: "",
        )
        val observedFontScale = if (config != null && config.fontScale > 0f) {
            config.fontScale
        } else {
            1f
        }
        if (!metricsTargetFontOverrideEnabled && targetFontFactor > 0f) {
            ResourcesFontScheduler.observeResourcesFontScale(
                resourceScope,
                packageName,
                observedFontScale,
                targetFontFactor,
            )
        }
        return FontMetricsRead.resolveScale(
            resourceScope,
            packageName,
            observedFontScale,
            targetFontFactor,
            metricsTargetFontOverrideEnabled,
        )
    }

    // Preserve the framework field's emulated value when writing settled metrics.
    @Suppress("DEPRECATION")
    private fun writeMetrics(
        resourceScope: Any?,
        metrics: DisplayMetrics,
        packageName: String?,
        densityDpi: Int,
        displayResult: VirtualDisplayOverride.Result?,
        preserveOwnPixels: Boolean,
        fontScale: Float,
    ) {
        val densityBefore = metrics.densityDpi
        // The identity probe is capture-only: it performs two reflection lookups and a
        // string build, so it must stay off the steady-state write path.
        if (RuntimeTransport.isCaptureActive) {
            val storedMetrics = ResourcesImplStoredMetrics.peek(resourceScope)
            val storedDensityBefore = storedMetrics?.densityDpi ?: -1
            val inputIdentity = System.identityHashCode(metrics)
            val implementationIdentity =
                ResourcesImplStoredMetrics.implementationIdentity(resourceScope)
            if (storedDensityBefore != densityDpi || storedDensityBefore == 441) {
                RuntimeHotPathEvents.countRoute(
                    "viewport.identity_probe",
                    "input=" + inputIdentity +
                            "_impl=" + implementationIdentity +
                            "_storedDensityBefore=" + storedDensityBefore +
                            "_target=" + densityDpi,
                )
            }
            if (storedDensityBefore == 441 &&
                stored441Observed.add("$packageName|$implementationIdentity")
            ) {
                RuntimeHotPathEvents.event(
                    packageName,
                    "viewport",
                    "viewport.identity_probe",
                    "stored_441",
                    "input=$inputIdentity, impl=$implementationIdentity, target=$densityDpi",
                )
            }
        }
        val density = DensityOverride.densityFromDpi(densityDpi)
        val viewportChanged = densityBefore != densityDpi ||
                metrics.density != density
        if (!preserveOwnPixels && displayResult != null &&
            displayResult.widthPx > 0 && displayResult.heightPx > 0
        ) {
            metrics.widthPixels = displayResult.widthPx
            metrics.heightPixels = displayResult.heightPx
        }
        metrics.densityDpi = densityDpi
        metrics.density = density
        metrics.scaledDensity = density * fontScale
        if (viewportChanged) {
            DensityOverride.alignProcessBitmapDensity(densityDpi)
            if (RuntimeTransport.isCaptureActive) {
                RuntimeHotPathEvents.countRoute(
                    "viewport.read_assert",
                    "from=" + densityBefore + "_to=" + densityDpi,
                )
            }
        } else {
            ResourcesReadHooker.recordMetricsSkip(
                packageName,
                "settled_generation_target",
                "source=ResourcesRead(getDisplayMetrics), reason=settled_generation_target",
            )
        }
    }
}
