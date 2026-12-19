package io.github.kwensiu.dpis.runtime.hyperos

import android.content.Context
import io.github.kwensiu.dpis.R
import io.github.kwensiu.dpis.applist.AppListItem
import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.diagnostics.DpisLog
import io.github.kwensiu.dpis.hyperos.HyperOsNativeProxyApplyPolicy

/**
 * Shared HyperOS native-proxy entry for save and restart. Callers supply toast and UI-thread
 * posting; this facade owns candidate checks, apply/rollback policy, and bind-mount execution.
 */
class HyperOsNativeProxyFacade(
    private val context: Context,
    private val showToast: (Int) -> Unit,
    private val runOnUiThread: (Runnable) -> Unit,
    private val metadataCandidateLookup: ((String) -> Boolean)? = null,
    private val mountExecutor: ((String, Boolean, ((Boolean) -> Unit)?) -> Unit)? = null,
) {
    fun isCandidate(item: AppListItem?): Boolean =
        HyperOsNativeProxyApplyPolicy.isCandidate(item, ::lookupMetadataCandidateSafely)

    fun syncAfterSave(item: AppListItem, store: DpisConfigStore?) {
        if (!isCandidate(item)) return
        val apply = HyperOsNativeProxyApplyPolicy.shouldApply(store, item.packageName)
        executeMount(item.packageName, apply, onFinished = null)
    }

    fun prepareForRestart(
        item: AppListItem?,
        store: DpisConfigStore?,
        onFinished: (Boolean) -> Unit,
    ): Boolean {
        val current = item ?: return false
        val shouldPrepare = HyperOsNativeProxyApplyPolicy.shouldPrepareForRestart(
            current,
            store,
            ::lookupMetadataCandidate,
        )
        if (!shouldPrepare) return false
        executeMount(current.packageName, apply = true, onFinished)
        return true
    }

    fun runAfterOptionalRestartPrepare(
        item: AppListItem?,
        store: DpisConfigStore?,
        prepareRestart: Boolean,
        onReady: () -> Unit,
    ) {
        if (!prepareRestart) {
            onReady()
            return
        }

        val current = item ?: run {
            onReady()
            return
        }
        val shouldPrepare = try {
            HyperOsNativeProxyApplyPolicy.shouldPrepareForRestart(
                current,
                store,
                ::lookupMetadataCandidate,
            )
        } catch (exception: RuntimeException) {
            showDetectionFailure()
            return
        }
        if (!shouldPrepare) {
            onReady()
            return
        }
        executeMount(current.packageName, apply = true) { success ->
            if (success) onReady()
        }
    }

    private fun lookupMetadataCandidate(packageName: String): Boolean =
        metadataCandidateLookup?.invoke(packageName)
            ?: HyperOsNativeAppDetector.queryNativeProxyCandidate(context.packageManager, packageName)

    private fun lookupMetadataCandidateSafely(packageName: String): Boolean = try {
        metadataCandidateLookup?.invoke(packageName)
            ?: HyperOsNativeAppDetector.isNativeProxyCandidate(context.packageManager, packageName)
    } catch (_: RuntimeException) {
        false
    }

    private fun showDetectionFailure() {
        runOnUiThread { showToast(R.string.dialog_hyperos_native_proxy_detection_failed) }
    }

    private fun executeMount(
        packageName: String,
        apply: Boolean,
        onFinished: ((Boolean) -> Unit)?,
    ) {
        mountExecutor?.let {
            it(packageName, apply, onFinished)
            return
        }
        Thread({
            val result = runMount(packageName, apply)
            val messageResId = if (apply) {
                R.string.dialog_hyperos_native_proxy_apply_failed
            } else {
                R.string.dialog_hyperos_native_proxy_unmount_failed
            }
            runOnUiThread {
                if (!result.success()) showToast(messageResId)
                onFinished?.invoke(result.success())
            }
        }, "DPIS-HyperOsNativeProxyMount").start()
    }

    private fun runMount(
        packageName: String,
        apply: Boolean,
    ): HyperOsNativeProxyBindMounter.MountResult {
        val plan = HyperOsNativeProxyBindMounter.createPlan(context, packageName)
        val result = if (apply) {
            HyperOsNativeProxyBindMounter.apply(plan)
        } else {
            HyperOsNativeProxyBindMounter.unmount(plan)
        }
        DpisLog.i(
            "HyperOS Native Proxy " +
                (if (apply) "apply" else "rollback") +
                " package=" + packageName +
                " success=" + result.success() +
                " output=" + result.output(),
        )
        return result
    }

}
