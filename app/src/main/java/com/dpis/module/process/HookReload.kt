package com.dpis.module.process

import android.content.Context
import com.dpis.module.BuildConfig
import com.dpis.module.DpisApplication
import com.dpis.module.R
import io.github.libxposed.service.HotReloadResult
import io.github.libxposed.service.XposedService
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReferenceArray

internal class HookReload(private val context: Context) {
    private data class Completion(val error: String?)

    fun reload(onAttempted: () -> Unit): String? {
        if (BuildConfig.DPIS_BUILD_VARIANT != "modern") {
            return failure(R.string.restart_hook_legacy)
        }
        val service = DpisApplication.xposedService ?: return failure(R.string.restart_hook_service_unavailable)
        val targets = try {
            val version = service.apiVersion
            if (version < XposedService.API_102) return failure(R.string.restart_hook_api_unavailable, version)
            service.runningTargets
        } catch (e: UnsupportedOperationException) {
            return failure(R.string.restart_hook_unsupported, reason(e))
        } catch (e: RuntimeException) {
            return failure(R.string.restart_hook_query_failed, reason(e))
        }
        if (targets.isEmpty()) return failure(R.string.restart_hook_no_targets)

        val completions = AtomicReferenceArray<Completion>(targets.size)
        val pending = CountDownLatch(targets.size)
        targets.forEachIndexed { index, target ->
            fun complete(error: String?) {
                if (completions.compareAndSet(index, null, Completion(error))) pending.countDown()
            }
            try {
                service.hotReloadModule(target, null) { _, result -> complete(describe(result)) }
            } catch (e: RuntimeException) {
                complete(context.getString(R.string.restart_hook_submission_failed, reason(e)))
            }
        }
        onAttempted()
        pending.await(30, TimeUnit.SECONDS)
        val unconfirmedReason = context.getString(R.string.restart_hook_timeout)
        return targets.indices.firstNotNullOfOrNull { index ->
            val completion = completions.get(index)
            if (completion == null) unconfirmedReason else completion.error
        }
    }

    private fun describe(result: HotReloadResult): String? {
        val status = when (result.status()) {
            HotReloadResult.Status.SUCCEEDED -> return null
            HotReloadResult.Status.FAILED -> if (result.message() == null) R.string.restart_hook_refused else R.string.restart_hook_failed
            HotReloadResult.Status.UNSUPPORTED -> R.string.restart_hook_target_unsupported
            HotReloadResult.Status.IN_PROGRESS -> R.string.restart_hook_in_progress
            HotReloadResult.Status.PROCESS_DIED -> R.string.restart_hook_process_died
        }
        val message = context.getString(status)
        return result.message()?.takeIf(String::isNotBlank)?.let {
            context.getString(R.string.restart_hook_error_detail, message, it)
        } ?: message
    }

    private fun failure(resId: Int, vararg args: Any) = context.getString(resId, *args)

    private fun reason(error: Exception): String = error.localizedMessage ?: error.javaClass.simpleName
}
