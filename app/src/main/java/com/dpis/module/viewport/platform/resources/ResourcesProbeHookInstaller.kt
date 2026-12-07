package com.dpis.module.viewport.platform.resources

import android.content.res.Configuration
import android.util.DisplayMetrics
import com.dpis.module.config.DpisConfigStore
import com.dpis.module.diagnostics.DpisLog
import com.dpis.module.diagnostics.RuntimeBridgeEvents
import com.dpis.module.diagnostics.RuntimeHotPathEvents
import com.dpis.module.diagnostics.device.RuntimeTransport
import com.dpis.module.hooks.HookRuntimePolicy
import com.dpis.module.runtime.ProcessScopedInstallGate
import com.dpis.module.runtime.hooks.HookBackend
import com.dpis.module.runtime.hooks.InstallAttemptAwareHookBackend
import com.dpis.module.runtime.probe.CallerTrace
import com.dpis.module.viewport.DensityOverride
import com.dpis.module.viewport.TargetViewportWidthResolver
import com.dpis.module.viewport.ViewportModePolicy
import com.dpis.module.viewport.ViewportOverride
import com.dpis.module.viewport.VirtualDisplayOverride
import java.lang.reflect.Field
import java.util.concurrent.atomic.AtomicInteger

object ResourcesProbeHookInstaller {
    private const val MAX_LOGS_PER_METHOD = 8
    private const val QQ_PACKAGE = "com.tencent.mobileqq"
    private const val MAX_QQ_OWNER_EVENTS = 64
    private const val QQ_FONT_MANAGER = "com.tencent.mobileqq.app.FontSettingManager"
    private const val QQ_GLOBAL_DENSITY_MANAGER =
        "com.tencent.mobileqq.app.utils.GlobalDisplayMetricsManager"
    private val displayMetricsLogCount = AtomicInteger()
    private val configurationLogCount = AtomicInteger()

    @Volatile
    private var targetPackageName: String? = null

    @Volatile
    private var configStore: DpisConfigStore? = null

    @Volatile
    private var runtimePolicy: HookRuntimePolicy? = null

    @Volatile
    private var probeHooksEnabled = false

    @Volatile
    private var qqManagerMetricsIsolationEnabled = false

    @Volatile
    private var installedPid = -1

    @Volatile
    private var targetClassLoader: ClassLoader? = null

    @Volatile
    private var qqCustomMetricsField: Field? = null

    @Volatile
    private var qqManagerHooksAttemptedLoader: ClassLoader? = null

    @Volatile
    private var qqManagerHooksReady = false
    private val qqManagerHookHandles = mutableListOf<HookBackend.HookHandle>()
    private val qqOwnerLookupReported = java.util.concurrent.atomic.AtomicBoolean()
    private val qqOwnerEventCount = AtomicInteger()

    @JvmStatic
    fun resetForHotReload() = synchronized(this) {
        installedPid = -1
        clearCapturedContextLocked()
    }

    /**
     * Resources hooks stay registered while QQ manager hooks are detached; the captured context
     * is cleared until the next install binds a package, store and policy.
     */
    private fun clearCapturedContextLocked() {
        clearQqManagerMetricsHooksLocked()
        targetPackageName = null
        configStore = null
        runtimePolicy = null
        probeHooksEnabled = false
        qqManagerMetricsIsolationEnabled = false
        targetClassLoader = null
        qqOwnerLookupReported.set(false)
        qqOwnerEventCount.set(0)
    }

    private fun clearQqManagerMetricsHooksLocked() {
        qqManagerHookHandles.asReversed().forEach { handle ->
            try {
                handle.unhook()
            } catch (exception: Exception) {
                DpisLog.w("QQ metrics owner hook cleanup failed: ${exception.javaClass.name}")
            }
        }
        qqManagerHookHandles.clear()
        qqCustomMetricsField = null
        qqManagerHooksAttemptedLoader = null
        qqManagerHooksReady = false
    }

    private fun bindCapturedContextLocked(
        packageName: String?,
        store: DpisConfigStore?,
        policy: HookRuntimePolicy?,
        classLoader: ClassLoader?,
        probeHooksEnabled: Boolean,
        qqManagerMetricsIsolationEnabled: Boolean,
    ) {
        clearQqManagerMetricsHooksLocked()
        targetPackageName = packageName
        configStore = store
        runtimePolicy = policy
        this.probeHooksEnabled = probeHooksEnabled
        this.qqManagerMetricsIsolationEnabled = qqManagerMetricsIsolationEnabled
        targetClassLoader = classLoader
        qqOwnerLookupReported.set(false)
        qqOwnerEventCount.set(0)
    }

    private fun adoptClassLoaderLocked(classLoader: ClassLoader) {
        clearQqManagerMetricsHooksLocked()
        targetClassLoader = classLoader
        qqOwnerLookupReported.set(false)
        qqOwnerEventCount.set(0)
    }

    @JvmStatic
    @Throws(ReflectiveOperationException::class)
    fun install(xposed: HookBackend, packageName: String?, store: DpisConfigStore?) {
        install(xposed, packageName, store, HookRuntimePolicy.fromStore(store))
    }

    @JvmStatic
    @Throws(ReflectiveOperationException::class)
    fun install(
        xposed: HookBackend,
        packageName: String?,
        store: DpisConfigStore?,
        policy: HookRuntimePolicy?,
        classLoader: ClassLoader? = null,
        probeHooksEnabled: Boolean = policy?.probeHooksEnabled == true,
        qqManagerMetricsIsolationEnabled: Boolean = false,
    ) {
        if (!probeHooksEnabled && !qqManagerMetricsIsolationEnabled) return
        installForProcess(
            xposed = xposed,
            packageName = packageName,
            store = store,
            policy = policy,
            currentProcessId = ProcessScopedInstallGate.currentPid(),
            classLoader = classLoader,
            probeHooksEnabled = probeHooksEnabled,
            qqManagerMetricsIsolationEnabled = qqManagerMetricsIsolationEnabled,
        )
    }

    internal fun installForProcess(
        xposed: HookBackend,
        packageName: String?,
        store: DpisConfigStore?,
        policy: HookRuntimePolicy?,
        currentProcessId: Int,
        classLoader: ClassLoader? = null,
        probeHooksEnabled: Boolean = policy?.probeHooksEnabled == true,
        qqManagerMetricsIsolationEnabled: Boolean = false,
    ) {
        if (!probeHooksEnabled && !qqManagerMetricsIsolationEnabled) return
        if (ProcessScopedInstallGate.isInstalledForProcess(installedPid, currentProcessId)) {
            refreshCapturedContext(
                xposed,
                packageName,
                store,
                policy,
                classLoader,
                probeHooksEnabled,
                qqManagerMetricsIsolationEnabled,
            )
            return
        }
        synchronized(this) {
            if (ProcessScopedInstallGate.isInstalledForProcess(installedPid, currentProcessId)) {
                refreshCapturedContextLocked(
                    packageName,
                    store,
                    policy,
                    classLoader,
                    probeHooksEnabled,
                    qqManagerMetricsIsolationEnabled,
                )
                installQqManagerMetricsHooksLocked(xposed, packageName, classLoader)
                return
            }

            bindCapturedContextLocked(
                packageName,
                store,
                policy,
                classLoader,
                probeHooksEnabled,
                qqManagerMetricsIsolationEnabled,
            )
            installQqManagerMetricsHooksLocked(xposed, packageName, classLoader)
            if (qqManagerMetricsIsolationEnabled && packageName == QQ_PACKAGE && classLoader == null) {
                qqManagerHooksAttemptedLoader = null
                qqManagerHooksReady = false
            }
            val resourcesClass = Class.forName(
                "android.content.res.Resources",
                false,
                ClassLoader.getSystemClassLoader()
            )
            val getDisplayMetricsMethod = resourcesClass.getDeclaredMethod("getDisplayMetrics")
            xposed.hook(getDisplayMetricsMethod)
                .setExceptionMode(HookBackend.ExceptionMode.PROTECTIVE)
                .intercept { chain ->
                    var result = chain.proceed()
                    if (result is DisplayMetrics) {
                        var metrics = result
                        val ownerPackage = targetPackageName
                        val qqOwnerMetrics = if (qqManagerMetricsIsolationEnabled &&
                            ownerPackage == QQ_PACKAGE && QqMetricsOwnerScope.isActive()
                        ) {
                            qqManagerMetricsOwner(ownerPackage)
                        } else {
                            null
                        }
                        if (qqOwnerMetrics != null) {
                            val original = metrics
                            metrics = qqOwnerMetrics
                            if (probeHooksEnabled &&
                                qqOwnerEventCount.incrementAndGet() <= MAX_QQ_OWNER_EVENTS
                            ) {
                                RuntimeHotPathEvents.event(
                                    ownerPackage,
                                    "viewport",
                                    "qq_manager_metrics_isolation",
                                    "owner",
                                    "live=" + System.identityHashCode(original) +
                                            ",owner=" + System.identityHashCode(metrics),
                                )
                            }
                        } else if (probeHooksEnabled) {
                            metrics = maybeOverrideDisplayMetrics(metrics)
                        }
                        if (probeHooksEnabled &&
                            displayMetricsLogCount.incrementAndGet() <= MAX_LOGS_PER_METHOD
                        ) {
                            DpisLog.i(appendCaller(buildDisplayMetricsLog(metrics)))
                        }
                        result = metrics
                    }
                    result
                }
            if (probeHooksEnabled) {
                if (packageName == QQ_PACKAGE) {
                    installDisplayMetricsCopyProbes(xposed)
                }
                val getConfigurationMethod = resourcesClass.getDeclaredMethod("getConfiguration")
                xposed.hook(getConfigurationMethod)
                    .setExceptionMode(HookBackend.ExceptionMode.PROTECTIVE)
                    .intercept { chain ->
                        var result = chain.proceed()
                        if (probeHooksEnabled && result is Configuration) {
                            val overridden = maybeOverrideConfiguration(result)
                            if (overridden !== result) result = overridden
                            if (configurationLogCount.incrementAndGet() <= MAX_LOGS_PER_METHOD) {
                                DpisLog.i(appendCaller(buildConfigurationLog(result)))
                            }
                        }
                        result
                    }
            }
            installedPid = currentProcessId
            DpisLog.i(if (probeHooksEnabled) "Resources probe hook ready" else "QQ metrics owner hook ready")
        }
    }

    @JvmStatic
    fun updateClassLoader(packageName: String?, classLoader: ClassLoader?): Boolean =
        synchronized(this) {
            updateClassLoaderLocked(packageName, classLoader)
        }

    /**
     * Rebinds the already-registered interceptors to a new package/store/policy/loader context.
     * A different package or a different loader is a new route context and rebinds everything;
     * an unchanged context keeps its captured loader and only fills a still-missing one.
     */
    private fun refreshCapturedContext(
        xposed: HookBackend,
        packageName: String?,
        store: DpisConfigStore?,
        policy: HookRuntimePolicy?,
        classLoader: ClassLoader?,
        probeHooksEnabled: Boolean,
        qqManagerMetricsIsolationEnabled: Boolean,
    ) {
        synchronized(this) {
            refreshCapturedContextLocked(
                packageName,
                store,
                policy,
                classLoader,
                probeHooksEnabled,
                qqManagerMetricsIsolationEnabled,
            )
            installQqManagerMetricsHooksLocked(xposed, packageName, classLoader)
        }
    }

    private fun refreshCapturedContextLocked(
        packageName: String?,
        store: DpisConfigStore?,
        policy: HookRuntimePolicy?,
        classLoader: ClassLoader?,
        probeHooksEnabled: Boolean,
        qqManagerMetricsIsolationEnabled: Boolean,
    ) {
        val packageChanged = packageName != null && targetPackageName != null &&
                packageName != targetPackageName
        val loaderChanged = classLoader != null && targetClassLoader != null &&
                classLoader !== targetClassLoader
        if (packageChanged || loaderChanged) {
            bindCapturedContextLocked(
                packageName ?: targetPackageName,
                store ?: configStore,
                policy ?: runtimePolicy,
                classLoader,
                probeHooksEnabled,
                qqManagerMetricsIsolationEnabled,
            )
        } else {
            if (packageName != null) targetPackageName = packageName
            if (store != null) configStore = store
            if (policy != null) runtimePolicy = policy
            if (classLoader != null && targetClassLoader == null) adoptClassLoaderLocked(classLoader)
            if (this.qqManagerMetricsIsolationEnabled && !qqManagerMetricsIsolationEnabled) {
                clearQqManagerMetricsHooksLocked()
            }
            this.probeHooksEnabled = probeHooksEnabled
            this.qqManagerMetricsIsolationEnabled = qqManagerMetricsIsolationEnabled
        }
    }

    private fun updateClassLoaderLocked(
        packageName: String?,
        classLoader: ClassLoader?,
    ): Boolean {
        if (classLoader == null || packageName.isNullOrBlank() ||
            !ProcessScopedInstallGate.isInstalledForCurrentProcess(installedPid)
        ) return false
        val packageChanged = targetPackageName != null && targetPackageName != packageName
        val loaderChanged = targetClassLoader != null && targetClassLoader !== classLoader
        if (packageChanged || loaderChanged) {
            bindCapturedContextLocked(
                packageName,
                configStore,
                runtimePolicy,
                classLoader,
                probeHooksEnabled,
                qqManagerMetricsIsolationEnabled,
            )
            return true
        }
        if (targetClassLoader == classLoader) return false
        targetPackageName = packageName
        adoptClassLoaderLocked(classLoader)
        return true
    }

    @JvmStatic
    fun bindQqManagerMetricsOwner(
        backend: HookBackend,
        packageName: String?,
        classLoader: ClassLoader?,
        ownerUserId: Int,
        processName: String,
        source: String,
    ) {
        if (packageName != QQ_PACKAGE || classLoader == null || !qqManagerMetricsIsolationEnabled) return
        bindQqManagerMetricsOwnerForProcess(
            backend,
            packageName,
            classLoader,
            ownerUserId,
            processName,
            source,
            ProcessScopedInstallGate.currentPid(),
        )
    }

    internal fun bindQqManagerMetricsOwnerForProcess(
        backend: HookBackend,
        packageName: String?,
        classLoader: ClassLoader?,
        ownerUserId: Int,
        processName: String,
        source: String,
        currentProcessId: Int,
    ) {
        if (packageName != QQ_PACKAGE || classLoader == null || !qqManagerMetricsIsolationEnabled) return
        synchronized(this) {
            if (!ProcessScopedInstallGate.isInstalledForProcess(installedPid, currentProcessId) ||
                targetPackageName != packageName
            ) return
            if (targetClassLoader !== classLoader) {
                refreshCapturedContextLocked(
                    packageName,
                    null,
                    null,
                    classLoader,
                    probeHooksEnabled,
                    qqManagerMetricsIsolationEnabled,
                )
            }
            if (!qqManagerHooksReady && qqManagerHooksAttemptedLoader === classLoader) {
                qqManagerHooksAttemptedLoader = null
            }
            val attempt = RuntimeBridgeEvents.emitQqManagerMetricsSupplementAttempt(
                packageName,
                ownerUserId,
                processName,
                source,
            )
            val attemptBackend = attempt?.let { identity ->
                (backend as? InstallAttemptAwareHookBackend)?.forInstallAttempt(identity)
            } ?: backend
            val install = {
                installQqManagerMetricsHooksLocked(attemptBackend, packageName, classLoader)
            }
            val attemptScope = attemptBackend as? InstallAttemptAwareHookBackend
            if (attempt != null && attemptScope != null) {
                attemptScope.withInstallAttemptScope(install)
            } else {
                install()
            }
        }
    }

    private fun installDisplayMetricsCopyProbes(
        xposed: HookBackend,
    ) {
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

    private fun installQqManagerMetricsHooksLocked(
        xposed: HookBackend?,
        packageName: String?,
        loader: ClassLoader?,
    ) {
        if (!qqManagerMetricsIsolationEnabled || packageName != QQ_PACKAGE || loader == null ||
            qqManagerHooksReady || qqManagerHooksAttemptedLoader === loader
        ) return
        val backend = xposed ?: return
        qqManagerHooksAttemptedLoader = loader
        qqManagerHooksReady = runCatching {
            val fontManager = Class.forName(QQ_FONT_MANAGER, false, loader)
            val globalManager = Class.forName(QQ_GLOBAL_DENSITY_MANAGER, false, loader)
            val contextClass = Class.forName("android.content.Context")
            val resourcesClass = Class.forName("android.content.res.Resources")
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
            qqCustomMetricsField = ownerField
            qqManagerHookHandles += handles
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

    private fun qqManagerMetricsOwner(packageName: String?): DisplayMetrics? {
        if (packageName != QQ_PACKAGE || !qqManagerMetricsIsolationEnabled || !qqManagerHooksReady) return null
        val loader = targetClassLoader ?: return null
        val field = qqCustomMetricsField ?: synchronized(this) {
            qqCustomMetricsField ?: runCatching {
                Class.forName(QQ_FONT_MANAGER, false, loader)
                    .getDeclaredField("customMetrics")
                    .also { it.isAccessible = true }
            }.getOrNull()?.also { qqCustomMetricsField = it }
        }
        val owner = runCatching { field?.get(null) as? DisplayMetrics }.getOrNull()
        if (probeHooksEnabled && qqOwnerLookupReported.compareAndSet(false, true)) {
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
        return owner
    }

    private fun describeQqDensityValue(value: DisplayMetrics?): String =
        if (value == null) "null" else
            "metrics@" + System.identityHashCode(value) +
                    "(dpi=" + value.densityDpi + ",pixels=" + value.widthPixels + "x" + value.heightPixels + ")"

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
                    ", source=" + describeQqDensityValue(source) +
                    ", receiver=" + System.identityHashCode(receiver) +
                    ", pixels=" + receiver.widthPixels + "x" + receiver.heightPixels +
                    ", caller=" + (CallerTrace.capture(packageName) ?: "unknown"),
        )
    }

    @JvmStatic
    fun createOverriddenDisplayMetrics(
        metrics: DisplayMetrics?,
        targetWidthDp: Int,
        fontScale: Float
    ): DisplayMetrics? {
        if (metrics == null || targetWidthDp <= 0 || metrics.densityDpi <= 0) return metrics
        val sourceWidthDp =
            maxOf(1, kotlin.math.round(metrics.widthPixels * 160f / metrics.densityDpi).toInt())
        val sourceHeightDp =
            maxOf(1, kotlin.math.round(metrics.heightPixels * 160f / metrics.densityDpi).toInt())
        val result = VirtualDisplayOverride.derive(
            sourceWidthDp, sourceHeightDp, minOf(sourceWidthDp, sourceHeightDp),
            metrics.densityDpi, metrics.widthPixels, metrics.heightPixels, targetWidthDp
        ) ?: return metrics
        return DisplayMetrics().apply {
            widthPixels = metrics.widthPixels
            heightPixels = metrics.heightPixels
            densityDpi = result.densityDpi
            density = DensityOverride.densityFromDpi(result.densityDpi)
            scaledDensity = DensityOverride.scaledDensityFrom(result.densityDpi, fontScale)
            xdpi = metrics.xdpi
            ydpi = metrics.ydpi
        }
    }

    @JvmStatic
    fun createOverriddenConfiguration(
        configuration: Configuration?,
        targetWidthDp: Int
    ): Configuration? {
        if (configuration == null || targetWidthDp <= 0) return configuration
        val result = ViewportOverride.derive(configuration, targetWidthDp) ?: return configuration
        return Configuration(configuration).also { ViewportOverride.apply(it, result) }
    }

    private fun maybeOverrideDisplayMetrics(metrics: DisplayMetrics): DisplayMetrics {
        val targetWidthDp =
            TargetViewportWidthResolver.resolve(configStore, targetPackageName) ?: return metrics
        val fontScale = if (metrics.density > 0) metrics.scaledDensity / metrics.density else 1.0f
        return createOverriddenDisplayMetrics(metrics, targetWidthDp, fontScale) ?: metrics
    }

    private fun maybeOverrideConfiguration(configuration: Configuration): Configuration {
        val targetWidthDp = TargetViewportWidthResolver.resolve(configStore, targetPackageName)
            ?: return configuration
        if (!ViewportModePolicy.shouldApplyConfigurationOverride(
                runtimePolicy,
                configStore,
                targetPackageName
            )
        ) return configuration
        return createOverriddenConfiguration(configuration, targetWidthDp) ?: configuration
    }

    @JvmStatic
    fun buildDisplayMetricsLog(metrics: DisplayMetrics): String =
        "Resources probe(getDisplayMetrics): widthPx=${metrics.widthPixels}, heightPx=${metrics.heightPixels}, " +
                "densityDpi=${metrics.densityDpi}, density=${metrics.density}, scaledDensity=${metrics.scaledDensity}"

    @JvmStatic
    fun buildConfigurationLog(configuration: Configuration): String =
        "Resources probe(getConfiguration): widthDp=${configuration.screenWidthDp}, " +
                "heightDp=${configuration.screenHeightDp}, smallestWidthDp=${configuration.smallestScreenWidthDp}, " +
                "densityDpi=${configuration.densityDpi}"

    private fun appendCaller(message: String): String {
        val caller = CallerTrace.capture(targetPackageName) ?: return message
        return "$message, caller=$caller"
    }
}
