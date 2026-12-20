package io.github.kwensiu.dpis.process

import io.github.kwensiu.dpis.BuildConfig
import io.github.kwensiu.dpis.DpisApplication
import io.github.libxposed.service.HotReloadResult
import io.github.libxposed.service.XposedService
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

private const val MAX_FAILURE_DETAIL_LENGTH = 240

internal fun hookReloadFailure(
    status: HotReloadResult.Status,
    message: String?,
): HookReloadFailure? {
    if (status == HotReloadResult.Status.SUCCEEDED) return null
    val detail = message?.takeIf(String::isNotBlank)?.take(MAX_FAILURE_DETAIL_LENGTH)
    val reason = when (status) {
        HotReloadResult.Status.SUCCEEDED -> error("Successful outcomes have no failure")
        HotReloadResult.Status.FAILED -> if (detail == null) {
            HookReloadFailure.Reason.REFUSED
        } else {
            HookReloadFailure.Reason.FRAMEWORK_FAILED
        }
        HotReloadResult.Status.UNSUPPORTED -> HookReloadFailure.Reason.UNSUPPORTED
        HotReloadResult.Status.IN_PROGRESS -> HookReloadFailure.Reason.IN_PROGRESS
        HotReloadResult.Status.PROCESS_DIED -> HookReloadFailure.Reason.PROCESS_DIED
    }
    return HookReloadFailure(reason, detail)
}

internal class HookReload {
    fun reload(
        onStarted: (Int) -> Unit,
        onProgress: (HookReloadProgressSnapshot) -> Unit,
    ): HookReloadOutcome {
        if (BuildConfig.DPIS_BUILD_VARIANT != "modern") {
            return HookReloadOutcome.NotStarted(HookReloadOutcome.NotStarted.Reason.LEGACY_BUILD)
        }
        val service = DpisApplication.xposedService ?: return HookReloadOutcome.FrameworkInactive
        val targets = try {
            val version = service.apiVersion
            if (version < XposedService.API_102) {
                return HookReloadOutcome.NotStarted(HookReloadOutcome.NotStarted.Reason.API_UNSUPPORTED)
            }
            service.runningTargets
        } catch (_: UnsupportedOperationException) {
            return HookReloadOutcome.NotStarted(HookReloadOutcome.NotStarted.Reason.QUERY_UNSUPPORTED)
        } catch (_: RuntimeException) {
            return HookReloadOutcome.NotStarted(HookReloadOutcome.NotStarted.Reason.QUERY_FAILED)
        }
        if (targets.isEmpty()) {
            return HookReloadOutcome.NotStarted(HookReloadOutcome.NotStarted.Reason.NO_TARGETS)
        }

        val pending = CountDownLatch(targets.size)
        val progress = HookReloadProgress(targets.size, onProgress)
        onStarted(targets.size)
        targets.forEachIndexed { index, target ->
            fun complete(failure: HookReloadFailure? = null) {
                if (progress.complete(index, failure)) pending.countDown()
            }
            try {
                service.hotReloadModule(target, null) { _, result ->
                    complete(hookReloadFailure(result.status(), result.message()))
                }
            } catch (error: RuntimeException) {
                complete(
                    HookReloadFailure(
                        HookReloadFailure.Reason.SUBMISSION_FAILED,
                        error.localizedMessage?.takeIf(String::isNotBlank),
                    ),
                )
            }
        }
        try {
            pending.await(RESPONSE_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        }
        return HookReloadOutcome.Finished(progress.finish())
    }

    private companion object {
        const val RESPONSE_TIMEOUT_SECONDS = 30L
    }
}
