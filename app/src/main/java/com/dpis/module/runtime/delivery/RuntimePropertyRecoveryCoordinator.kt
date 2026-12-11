package com.dpis.module.runtime.delivery

import android.content.Context
import com.dpis.module.config.DpisConfigStore
import com.dpis.module.root.RootAccessProbe
import com.dpis.module.fonts.hookdomain.PropertySyncer
import com.dpis.module.quirks.WechatDpiPropertySyncer
import com.dpis.module.runtime.font.FontRuntimePropertySyncer
import com.dpis.module.runtime.transport.RootCommandRunner
import com.dpis.module.viewport.ViewportPropertySyncer
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/**
 * Replays the persisted per-package runtime mirrors into system properties.
 *
 * Also retries directed clears from successful restores after process start,
 * package replacement, or root recovery.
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

    internal fun clearRemovedTargets(
        context: Context,
        store: DpisConfigStore,
        ownerUserId: Int,
        packages: Set<String>,
    ) {
        val pending = pendingClears(context)
        pending.record(ownerUserId, packages)
        resyncExecutor.execute { retryClears(pending, store) }
    }

    @JvmStatic
    fun resyncConfiguredTargetsAsync(context: Context, store: DpisConfigStore?) {
        if (store == null) {
            return
        }
        synchronized(resyncLock) {
            pendingResyncTarget = (context.applicationContext ?: context) to store
            pendingResync?.cancel(false)
            // App start commonly observes a local store before the LSPosed-backed store is
            // available. Publish only the latest snapshot instead of replaying both stores.
            pendingResync = resyncExecutor.schedule(
                ::resyncLatestStore,
                RESYNC_COALESCE_DELAY_MS,
                TimeUnit.MILLISECONDS,
            )
        }
    }

    private fun resyncLatestStore() {
        val (context, store) = synchronized(resyncLock) {
            pendingResyncTarget.also {
                pendingResyncTarget = null
                pendingResync = null
            }
        } ?: return

        retryClears(pendingClears(context), store)

        // Keep runtime mirrors in sync; persisted config remains the source of truth.
        RuntimeDebugPropertySyncer.publishAsync(
            store.isGlobalLogEnabled(),
            store.isFontDebugOverlayEnabled,
        )
        ViewportPropertySyncer.syncConfiguredTargetsAsync(store)
        FontRuntimePropertySyncer.syncConfiguredTargetsAsync(store)
        PropertySyncer.syncConfiguredTargetsAsync(store)
        WechatDpiPropertySyncer.syncConfiguredTargetsAsync(store)
    }

    private fun pendingClears(context: Context) = PendingRuntimePropertyClears(
        context.getSharedPreferences("runtime_property_pending_clears", Context.MODE_PRIVATE),
    )

    private fun retryClears(pending: PendingRuntimePropertyClears, store: DpisConfigStore) {
        pending.retry(
            store,
            RootAccessProbe.cachedResult().status == RootAccessProbe.Status.AVAILABLE,
            RootCommandRunner::run,
        )
    }
}
