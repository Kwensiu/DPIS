package io.github.kwensiu.dpis.runtime.delivery

import android.content.Context
import android.os.Handler
import android.os.Looper
import io.github.kwensiu.dpis.DpisApplication
import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.root.RootAccessProbe
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Replays the persisted per-package runtime mirrors into system properties.
 *
 * Also retries owner-scoped clears after process start, package replacement, or root recovery.
 */
object RuntimePropertyRecoveryCoordinator {
    private const val RESYNC_COALESCE_DELAY_MS = 500L
    private val resyncLock = Any()
    private val resyncExecutor: ScheduledExecutorService =
        Executors.newSingleThreadScheduledExecutor { runnable ->
            Thread(runnable, "DPIS-runtime-property-recovery").apply {
                isDaemon = true
            }
        }

    private var pendingResyncTarget: Pair<Context, DpisConfigStore>? = null
    private var pendingResync: ScheduledFuture<*>? = null
    private val failureProbePending = AtomicBoolean()

    @Volatile
    internal var pendingClears: PendingRuntimePropertyClears? = null
        private set

    internal fun initialize(context: Context) {
        pendingClears = createPendingClears(context)
    }

    internal fun requestAfterWriteFailure() {
        if (!failureProbePending.compareAndSet(false, true)) return
        val mainHandler = Handler(Looper.getMainLooper())
        mainHandler.postDelayed({
            RootAccessProbe.refreshAsync { result ->
                if (result?.status == RootAccessProbe.Status.AVAILABLE) {
                    // The cached state may already say root is available.
                    mainHandler.post { DpisApplication.onRootAccessDetected() }
                }
                failureProbePending.set(false)
            }
        }, RESYNC_COALESCE_DELAY_MS)
    }

    internal fun clearRemovedTargets(
        context: Context,
        store: DpisConfigStore,
        ownerUserId: Int,
        packages: Set<String>,
    ) {
        val pending = pendingClears ?: createPendingClears(context)
        pending.record(ownerUserId, packages)
        resyncExecutor.execute { retryClears(pending, store) }
    }

    @JvmStatic
    fun resyncConfiguredTargetsAsync(context: Context, store: DpisConfigStore?) {
        if (store == null) {
            return
        }
        synchronized(resyncLock) {
            val target = (context.applicationContext ?: context) to store
            pendingResyncTarget = target
            pendingResync?.cancel(false)
            // App start commonly observes a local store before the LSPosed-backed store is
            // available. Publish only the latest snapshot instead of replaying both stores.
            pendingResync = resyncExecutor.schedule(
                { resyncLatestStore(target) },
                RESYNC_COALESCE_DELAY_MS,
                TimeUnit.MILLISECONDS,
            )
        }
    }

    private fun resyncLatestStore(target: Pair<Context, DpisConfigStore>) {
        synchronized(resyncLock) {
            if (pendingResyncTarget !== target) return
            pendingResyncTarget = null
            pendingResync = null
        }
        val (context, store) = target
        if (RootAccessProbe.cachedResult().status != RootAccessProbe.Status.AVAILABLE) return

        retryClears(pendingClears ?: createPendingClears(context), store)

        // Keep runtime mirrors in sync; persisted config remains the source of truth.
        RuntimeDebugPropertySyncer.publishAsync(
            store.isGlobalLogEnabled(),
            store.isFontDebugOverlayEnabled,
            fromRecovery = true,
        )
        PackageRuntimeProperties.shared.replayConfigured(store)
    }

    private fun createPendingClears(context: Context) = PendingRuntimePropertyClears(
        context.getSharedPreferences("runtime_property_pending_clears", Context.MODE_PRIVATE),
    )

    private fun retryClears(pending: PendingRuntimePropertyClears, store: DpisConfigStore) {
        pending.retry(
            store,
            RootAccessProbe.cachedResult().status == RootAccessProbe.Status.AVAILABLE,
        )
    }
}
