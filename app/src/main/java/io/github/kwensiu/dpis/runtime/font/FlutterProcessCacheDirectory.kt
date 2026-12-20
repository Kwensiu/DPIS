package io.github.kwensiu.dpis.runtime.font

import android.app.Application
import android.content.Context
import io.github.kwensiu.dpis.diagnostics.DpisLog
import io.github.kwensiu.dpis.runtime.hooks.HookBackend
import java.io.File
import java.io.IOException

internal class FlutterProcessGeneration {
    @Volatile
    private var generation = 0L

    fun snapshot(): Long = generation

    @Synchronized
    fun reset() {
        generation++
    }

    @Synchronized
    fun runIfCurrent(
        expectedGeneration: Long,
        action: () -> Unit,
    ): Boolean {
        if (expectedGeneration != generation) return false
        action()
        return true
    }
}

internal object FlutterProcessCacheDirectory {
    @Volatile
    private var capturedDirectory: File? = null

    private data class PendingAction(
        val generation: Long,
        val action: (File) -> Unit,
    )

    private val lock = Any()
    private val pendingActions = mutableListOf<PendingAction>()
    private val lifecycle = FlutterProcessGeneration()
    private var attachHookInstalled = false

    fun current(): File? = capturedDirectory ?: applicationCacheDirectory()

    // ActivityThread has no public static application lookup; this is a best-effort guarded fallback.
    @Suppress("PrivateApi", "DiscouragedPrivateApi")
    fun applicationCacheDirectory(): File? {
        val result =
            runCatching {
                val activityThread = Class.forName("android.app.ActivityThread")
                val application =
                    activityThread.getDeclaredMethod("currentApplication").invoke(null) as? Application
                        ?: throw IOException("current application is unavailable")
                application.cacheDir
            }
        return result.getOrElse {
            DpisLog.e("DPIS_FONT Flutter currentApplication cache unavailable; waiting for Application.attach", it)
            null
        }
    }

    fun withDirectory(
        backend: HookBackend?,
        packageName: String,
        action: (File) -> Unit,
    ) {
        val requestGeneration = lifecycle.snapshot()
        val cacheDirectory = current()
        when {
            cacheDirectory != null -> {
                runAction(requestGeneration, cacheDirectory, action)
            }

            backend == null -> {
                DpisLog.e(
                    "DPIS_FONT Flutter cache directory deferred without hook backend: package=$packageName",
                    IOException("hook backend unavailable"),
                )
            }

            else -> {
                val accepted =
                    synchronized(lock) {
                        if (requestGeneration != lifecycle.snapshot()) {
                            false
                        } else {
                            pendingActions += PendingAction(requestGeneration, action)
                            true
                        }
                    }
                if (accepted) {
                    installAttachHook(backend, packageName, requestGeneration)
                    current()?.let { dispatchPendingActions(requestGeneration, it, packageName) }
                }
            }
        }
    }

    fun resetForHotReload() {
        synchronized(lock) {
            lifecycle.reset()
            pendingActions.clear()
            capturedDirectory = null
        }
    }

    // Application.attach is hooked only as a guarded fallback to capture the app's cache directory.
    @Suppress("TooGenericExceptionCaught", "DiscouragedPrivateApi")
    private fun installAttachHook(
        backend: HookBackend,
        packageName: String,
        hookGeneration: Long,
    ) {
        synchronized(lock) {
            if (hookGeneration != lifecycle.snapshot() || attachHookInstalled) return
            attachHookInstalled = true
        }
        try {
            val attach = Application::class.java.getDeclaredMethod("attach", Context::class.java)
            backend
                .hook(attach)
                .setExceptionMode(HookBackend.ExceptionMode.PROTECTIVE)
                .intercept { chain ->
                    val attachGeneration = lifecycle.snapshot()
                    val result = chain.proceed()
                    captureContextCacheDirectory(
                        chain.getArg(0) as? Context,
                        packageName,
                        attachGeneration,
                    )
                    result
                }
        } catch (throwable: Throwable) {
            synchronized(lock) {
                attachHookInstalled = false
            }
            DpisLog.e(
                "DPIS_FONT Flutter Application.attach cache hook failed: package=$packageName",
                throwable,
            )
        }
    }

    private fun captureContextCacheDirectory(
        context: Context?,
        packageName: String,
        attachGeneration: Long,
    ) {
        if (context == null) {
            DpisLog.e(
                "DPIS_FONT Flutter Application.attach supplied no Context: package=$packageName",
                IOException("Application.attach Context unavailable"),
            )
            return
        }
        val cacheDirectory =
            runCatching { context.cacheDir }.getOrElse {
                DpisLog.e("DPIS_FONT Flutter Context cacheDir unavailable: package=$packageName", it)
                null
            }
        if (cacheDirectory == null) {
            DpisLog.e(
                "DPIS_FONT Flutter Application.attach cacheDir unavailable: package=$packageName",
                IOException("Context.cacheDir returned null"),
            )
            return
        }
        dispatchPendingActions(attachGeneration, cacheDirectory, packageName)
    }

    private fun dispatchPendingActions(
        actionGeneration: Long,
        cacheDirectory: File,
        packageName: String,
    ) {
        val actions =
            synchronized(lock) {
                if (actionGeneration != lifecycle.snapshot()) return
                capturedDirectory = cacheDirectory
                DpisLog.i(
                    "DPIS_FONT Flutter process cache directory captured: package=$packageName, " +
                        "path=${cacheDirectory.absolutePath}",
                )
                pendingActions
                    .filter { it.generation == actionGeneration }
                    .also { pendingActions.removeAll(it.toSet()) }
            }
        actions.forEach { pending ->
            runCatching { runAction(pending.generation, cacheDirectory, pending.action) }
                .onFailure { DpisLog.e("DPIS_FONT Flutter deferred cache action failed", it) }
        }
    }

    private fun runAction(
        actionGeneration: Long,
        cacheDirectory: File,
        action: (File) -> Unit,
    ) {
        synchronized(lock) {
            lifecycle.runIfCurrent(actionGeneration) { action(cacheDirectory) }
        }
    }
}
