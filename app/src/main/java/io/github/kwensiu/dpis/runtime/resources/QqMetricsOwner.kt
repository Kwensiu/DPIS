package io.github.kwensiu.dpis.runtime.resources

import android.content.Context
import android.content.res.Resources
import android.util.DisplayMetrics
import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.diagnostics.DpisLog
import io.github.kwensiu.dpis.diagnostics.RuntimeBridgeEvents
import io.github.kwensiu.dpis.diagnostics.RuntimeHotPathEvents
import io.github.kwensiu.dpis.diagnostics.device.RuntimeTransport
import io.github.kwensiu.dpis.runtime.ProcessScopedInstallGate
import io.github.kwensiu.dpis.runtime.hooks.HookBackend
import io.github.kwensiu.dpis.runtime.hooks.InstallAttemptAwareHookBackend
import io.github.kwensiu.dpis.runtime.probe.CallerTrace
import java.lang.reflect.Field

/** Owns QQ's manager registrations and the metrics object consumed by those managers. */
object QqMetricsOwner {
    private const val QQ_PACKAGE = "com.tencent.mobileqq"
    private const val QQ_FONT_MANAGER = "com.tencent.mobileqq.app.FontSettingManager"
    private const val QQ_GLOBAL_DENSITY_MANAGER =
        "com.tencent.mobileqq.app.utils.GlobalDisplayMetricsManager"
    private const val MAX_QQ_OWNER_EVENTS = 64

    @Volatile
    private var targetPackageName: String? = null

    @Volatile
    private var targetClassLoader: ClassLoader? = null

    @Volatile
    private var probeHooksEnabled = false

    @Volatile
    private var isolationEnabled = false

    @Volatile
    private var installedPid = -1

    @Volatile
    private var customMetricsField: Field? = null

    @Volatile
    private var attemptedLoader: ClassLoader? = null

    @Volatile
    private var hooksReady = false
    private var copyProbesInstalled = false
    private val hookHandles = mutableListOf<HookBackend.HookHandle>()
    private val ownerLookupReported = java.util.concurrent.atomic.AtomicBoolean()
    private val ownerEventCount = java.util.concurrent.atomic.AtomicInteger()

    @JvmStatic
    fun resetForHotReload() = synchronized(this) {
        installedPid = -1
        clearManagerHooksLocked()
        targetPackageName = null
        targetClassLoader = null
        probeHooksEnabled = false
        isolationEnabled = false
        ownerLookupReported.set(false)
        ownerEventCount.set(0)
        copyProbesInstalled = false
        DisplayMetricsProviderRegistry.clear()
    }
    private fun clearManagerHooksLocked() {
        hookHandles.asReversed().forEach { handle ->
            try {
                handle.unhook()
            } catch (exception: Exception) {
                DpisLog.w("QQ metrics owner hook cleanup failed: ${exception.javaClass.name}")
            }
        }
        hookHandles.clear()
        customMetricsField = null
        attemptedLoader = null
        hooksReady = false
    }

    private fun bindContextLocked(
        packageName: String?,
        classLoader: ClassLoader?,
        probeHooksEnabled: Boolean,
        isolationEnabled: Boolean,
    ) {
        clearManagerHooksLocked()
        targetPackageName = packageName
        targetClassLoader = classLoader
        this.probeHooksEnabled = probeHooksEnabled
        this.isolationEnabled = isolationEnabled
        ownerLookupReported.set(false)
        ownerEventCount.set(0)
    }

    @JvmStatic
    internal fun installForProcess(
        xposed: HookBackend,
        packageName: String?,
        classLoader: ClassLoader?,
        currentProcessId: Int,
        probeHooksEnabled: Boolean,
        isolationEnabled: Boolean,
    ) {
        if (packageName != QQ_PACKAGE) return
        synchronized(this) {
            if (ProcessScopedInstallGate.isInstalledForProcess(installedPid, currentProcessId)) {
                val loaderChanged = classLoader != null && targetClassLoader != null &&
                        classLoader !== targetClassLoader
                if (loaderChanged) {
                    bindContextLocked(packageName, classLoader, probeHooksEnabled, isolationEnabled)
                } else {
                    this.probeHooksEnabled = probeHooksEnabled
                    this.isolationEnabled = isolationEnabled
                    if (classLoader != null && targetClassLoader == null) {
                        targetClassLoader = classLoader
                    }
                }
            } else {
                bindContextLocked(packageName, classLoader, probeHooksEnabled, isolationEnabled)
                installedPid = currentProcessId
            }
            if (probeHooksEnabled && !copyProbesInstalled) {
                installDisplayMetricsCopyProbes(xposed)
                copyProbesInstalled = true
            }
            if (isolationEnabled) {
                DisplayMetricsProviderRegistry.install(::selectMetrics)
                installManagerHooksLocked(xposed, packageName, classLoader ?: targetClassLoader)
            } else {
                clearManagerHooksLocked()
                DisplayMetricsProviderRegistry.clear()
            }
        }
    }

    @JvmStatic
    fun updateClassLoader(packageName: String?, classLoader: ClassLoader?): Boolean =
        synchronized(this) {
            if (classLoader == null || packageName.isNullOrBlank() ||
                !ProcessScopedInstallGate.isInstalledForCurrentProcess(installedPid)
            ) return false
            val packageChanged = targetPackageName != null && targetPackageName != packageName
            val loaderChanged = targetClassLoader != null && targetClassLoader !== classLoader
            if (packageChanged || loaderChanged) {
                bindContextLocked(packageName, classLoader, probeHooksEnabled, isolationEnabled)
                DisplayMetricsProviderRegistry.install(::selectMetrics)
                return true
            }
            if (targetClassLoader == classLoader) return false
            targetPackageName = packageName
            targetClassLoader = classLoader
            ownerLookupReported.set(false)
            ownerEventCount.set(0)
            true
        }

    @JvmStatic
    fun bindOwner(
        backend: HookBackend,
        packageName: String?,
        classLoader: ClassLoader?,
        ownerUserId: Int,
        processName: String,
        source: String,
    ) {
        if (packageName != QQ_PACKAGE || classLoader == null || !isolationEnabled) return
        bindOwnerForProcess(
            backend,
            packageName,
            classLoader,
            ownerUserId,
            processName,
            source,
            ProcessScopedInstallGate.currentPid(),
        )
    }

    internal fun bindOwnerForProcess(
        backend: HookBackend,
        packageName: String?,
        classLoader: ClassLoader?,
        ownerUserId: Int,
        processName: String,
        source: String,
        currentProcessId: Int,
    ) {
        if (packageName != QQ_PACKAGE || classLoader == null || !isolationEnabled) return
        synchronized(this) {
            if (!ProcessScopedInstallGate.isInstalledForProcess(installedPid, currentProcessId) ||
                targetPackageName != packageName
            ) return
            if (targetClassLoader !== classLoader) {
                bindContextLocked(packageName, classLoader, probeHooksEnabled, isolationEnabled)
                DisplayMetricsProviderRegistry.install(::selectMetrics)
            }
            if (!hooksReady && attemptedLoader === classLoader) attemptedLoader = null
            val attempt = RuntimeBridgeEvents.emitQqManagerMetricsSupplementAttempt(
                packageName,
                ownerUserId,
                processName,
                source,
            )
            val attemptBackend = attempt?.let { identity ->
                (backend as? InstallAttemptAwareHookBackend)?.forInstallAttempt(identity)
            } ?: backend
            val install = { installManagerHooksLocked(attemptBackend, packageName, classLoader) }
            val attemptScope = attemptBackend as? InstallAttemptAwareHookBackend
            if (attempt != null && attemptScope != null) {
                attemptScope.withInstallAttemptScope(install)
            } else {
                install()
            }
        }
    }

    private fun installManagerHooksLocked(
        xposed: HookBackend?,
        packageName: String?,
        loader: ClassLoader?,
    ) {
        if (!isolationEnabled || packageName != QQ_PACKAGE || loader == null ||
            hooksReady || attemptedLoader === loader
        ) return
        val backend = xposed ?: return
        attemptedLoader = loader
        hooksReady = runCatching {
            val fontManager = Class.forName(QQ_FONT_MANAGER, false, loader)
            val globalManager = Class.forName(QQ_GLOBAL_DENSITY_MANAGER, false, loader)
            val contextClass = Class.forName(Context::class.java.name)
            val resourcesClass = Class.forName(Resources::class.java.name)
            val methods = listOf(
                fontManager.getDeclaredMethod(
                    "setCustomDensity",
                    contextClass,
                    Float::class.javaPrimitiveType,
                    Boolean::class.javaPrimitiveType,
                ),
                fontManager.getDeclaredMethod("needToSet", resourcesClass),
                fontManager.getDeclaredMethod(
                    "doFontLevelSetting",
                    contextClass,
                    Boolean::class.javaPrimitiveType,
                    Boolean::class.javaPrimitiveType,
                ),
                globalManager.getDeclaredMethod("adjustDisplayMetrics", contextClass),
                globalManager.getDeclaredMethod(
                    "adjustDisplayMetrics",
                    contextClass,
                    Float::class.javaPrimitiveType,
                    Boolean::class.javaPrimitiveType,
                    Boolean::class.javaPrimitiveType,
                ),
                globalManager.getDeclaredMethod("densityResourceSetToOrigin", contextClass),
                globalManager.getDeclaredMethod("checkDensity", resourcesClass),
            )
            val ownerField = fontManager.getDeclaredField("customMetrics")
                .also { it.isAccessible = true }
            val handles = ArrayList<HookBackend.HookHandle>(methods.size)
            try {
                methods.forEach { method ->
                    handles += backend.hook(method)
                        .setExceptionMode(HookBackend.ExceptionMode.PROTECTIVE)
                        .intercept { chain -> QqMetricsOwnerScope.around { chain.proceed() } }
                }
            } catch (throwable: Throwable) {
                handles.asReversed().forEach { handle -> runCatching { handle.unhook() } }
                throw throwable
            }
            customMetricsField = ownerField
            hookHandles += handles
            if (probeHooksEnabled) {
                RuntimeHotPathEvents.event(
                    packageName,
                    "viewport",
                    "qq_manager_metrics_hooks",
                    "ready",
                    "loader=" + loader.javaClass.name,
                )
            }
            true
        }.getOrElse { throwable ->
            DpisLog.w("QQ metrics owner hooks unavailable: ${throwable.javaClass.name}")
            false
        }
    }


    private fun installDisplayMetricsCopyProbes(xposed: HookBackend) {
        val displayMetricsClass = DisplayMetrics::class.java
        val setTo = displayMetricsClass.getDeclaredMethod("setTo", DisplayMetrics::class.java)
        xposed.hook(setTo)
            .setExceptionMode(HookBackend.ExceptionMode.PROTECTIVE)
            .intercept { chain ->
                val receiver = chain.thisObject as? DisplayMetrics
                val source = chain.args.firstOrNull() as? DisplayMetrics
                val before = receiver?.densityDpi ?: 0
                val result = chain.proceed()
                recordDisplayMetricsCopy(targetPackageName, "setTo", receiver, before, source)
                result
            }
        val setToDefaults = displayMetricsClass.getDeclaredMethod("setToDefaults")
        xposed.hook(setToDefaults)
            .setExceptionMode(HookBackend.ExceptionMode.PROTECTIVE)
            .intercept { chain ->
                val receiver = chain.thisObject as? DisplayMetrics
                val before = receiver?.densityDpi ?: 0
                val result = chain.proceed()
                recordDisplayMetricsCopy(targetPackageName, "setToDefaults", receiver, before, null)
                result
            }
    }

    private fun recordDisplayMetricsCopy(
        packageName: String?,
        methodName: String,
        receiver: DisplayMetrics?,
        before: Int,
        source: DisplayMetrics?,
    ) {
        if (!RuntimeTransport.isCaptureActive || receiver == null) return
        val after = receiver.densityDpi
        if (before != 392 && before != 441 && after != 392 && after != 441) return
        RuntimeHotPathEvents.event(
            packageName,
            "viewport",
            "display_metrics_copy_writer",
            "after",
            "method=" + methodName +
                    ", beforeDpi=" + before +
                    ", afterDpi=" + after +
                    ", source=" + describeDensityValue(source) +
                    ", receiver=" + System.identityHashCode(receiver) +
                    ", pixels=" + receiver.widthPixels + "x" + receiver.heightPixels +
                    ", caller=" + (CallerTrace.capture(packageName) ?: "unknown"),
        )
    }

    private fun describeDensityValue(value: DisplayMetrics?): String =
        if (value == null) "null" else
            "metrics@" + System.identityHashCode(value) +
                    "(dpi=" + value.densityDpi + ",pixels=" + value.widthPixels + "x" + value.heightPixels + ")"

    private fun selectMetrics(packageName: String?, fallback: DisplayMetrics): DisplayMetrics? {
        if (packageName != QQ_PACKAGE || !isolationEnabled || !hooksReady ||
            !QqMetricsOwnerScope.isActive()
        ) return null
        val loader = targetClassLoader ?: return null
        val field = customMetricsField ?: synchronized(this) {
            customMetricsField ?: runCatching {
                Class.forName(QQ_FONT_MANAGER, false, loader)
                    .getDeclaredField("customMetrics")
                    .also { it.isAccessible = true }
            }.getOrNull()?.also { customMetricsField = it }
        }
        val owner = runCatching { field?.get(null) as? DisplayMetrics }.getOrNull()
        if (probeHooksEnabled && ownerLookupReported.compareAndSet(false, true)) {
            RuntimeHotPathEvents.event(
                packageName,
                "viewport",
                "qq_manager_metrics_owner_lookup",
                if (owner != null) "resolved" else "missing",
                "loader=" + loader.javaClass.name +
                        ",field=" + (field?.declaringClass?.name ?: "null") +
                        ",owner=" + (owner?.let { System.identityHashCode(it) } ?: "null"),
            )
        }
        if (owner != null && probeHooksEnabled &&
            ownerEventCount.incrementAndGet() <= MAX_QQ_OWNER_EVENTS
        ) {
            RuntimeHotPathEvents.event(
                packageName,
                "viewport",
                "qq_manager_metrics_isolation",
                "owner",
                "live=" + System.identityHashCode(fallback) +
                        ",owner=" + System.identityHashCode(owner),
            )
        }
        return owner
    }

}
