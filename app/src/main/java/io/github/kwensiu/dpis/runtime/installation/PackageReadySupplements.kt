package io.github.kwensiu.dpis.runtime.installation

import io.github.kwensiu.dpis.config.ConfigSnapshot
import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.config.ModulePackagePlan
import io.github.kwensiu.dpis.diagnostics.DpisLog
import io.github.kwensiu.dpis.diagnostics.RuntimeBridgeEvents
import io.github.kwensiu.dpis.fonts.library.store.LibraryStore
import io.github.kwensiu.dpis.hooks.HookExecutionPlanner
import io.github.kwensiu.dpis.hooks.HookRuntimePolicy
import io.github.kwensiu.dpis.runtime.RuntimeCoordinator
import io.github.kwensiu.dpis.runtime.application.AppProcessHookInstaller
import io.github.kwensiu.dpis.runtime.chromium.ChromiumViewportProbeHookInstaller
import io.github.kwensiu.dpis.runtime.font.FlutterProcessCacheDirectory
import io.github.kwensiu.dpis.runtime.font.FlutterSettingsFontHookInstaller
import io.github.kwensiu.dpis.runtime.font.HyperOsFlutterFontHookInstaller
import io.github.kwensiu.dpis.runtime.hooks.HookBackend
import io.github.kwensiu.dpis.runtime.hooks.InstallAttemptAwareHookBackend
import io.github.kwensiu.dpis.runtime.probe.DebugPackageOverride
import io.github.kwensiu.dpis.runtime.systemserver.HostProcess
import io.github.kwensiu.dpis.runtime.webapk.WebApkRuntimeOwnerBridge
import io.github.kwensiu.dpis.runtime.resources.QqMetricsOwner

enum class FlutterRetryLifecycleSource(val sourceTag: String) {
    PACKAGE_READY("package-ready"),
    HOT_RELOAD_REPLAY("hot-reload-replay"),
}

enum class TypefaceRetryLifecycleSource(val sourceTag: String) {
    PACKAGE_READY("package-ready"),
    HOT_RELOAD_REPLAY("hot-reload-replay"),
}
enum class QqManagerMetricsRetryLifecycleSource(val sourceTag: String) {
    PACKAGE_READY("package-ready"),
    HOT_RELOAD_REPLAY("hot-reload-replay"),
}

internal fun openFontLibraryOrNull(
    openFontLibrary: () -> LibraryStore,
    onFailure: (Exception) -> Unit,
): LibraryStore? =
    try {
        openFontLibrary()
    } catch (exception: Exception) {
        onFailure(exception)
        null
    }

class PackageReadySupplements(
    private val backend: HookBackend,
    private val coordinator: RuntimeCoordinator,
    private val diagnostics: RuntimeInstallLog,
    private val openFontLibrary: () -> LibraryStore,
) {
    private val currentProcessName: String
        get() = coordinator.snapshot().processName ?: "unknown"

    fun bindQqManagerMetricsOwner(
        store: DpisConfigStore,
        processName: String,
        packageName: String?,
        classLoader: ClassLoader?,
        lifecycleSource: QqManagerMetricsRetryLifecycleSource,
    ) {
        QqMetricsOwner.bindOwner(
            backend,
            packageName,
            classLoader,
            store.packageConfigOwnerUserId(),
            processName,
            lifecycleSource.sourceTag,
        )
    }

    fun installChromiumViewportProbe(packageName: String?, classLoader: ClassLoader?) {
        if (WebApkRuntimeOwnerBridge.CHROME_PACKAGE != packageName ||
            classLoader == null ||
            !DebugPackageOverride.matches("debug.dpis.webapk.chromium_probe_package", packageName)
        ) {
            return
        }
        try {
            ChromiumViewportProbeHookInstaller.install(backend, classLoader)
        } catch (throwable: Throwable) {
            DpisLog.e("DPIS_WEBAPK Chromium viewport probe failed", throwable)
        }
    }

    fun retryFlutterHooksWithAppClassLoader(
        store: DpisConfigStore,
        snapshot: ConfigSnapshot,
        classLoader: ClassLoader?,
        packageName: String?,
        lifecycleSource: FlutterRetryLifecycleSource,
    ) {
        if (classLoader == null || packageName == null || HostProcess.isSystemServer(
                currentProcessName,
                packageName
            )
        ) {
            return
        }
        QqMetricsOwner.updateClassLoader(packageName, classLoader)
        val packagePlan = ModulePackagePlan.resolve(snapshot, packageName)
        if (!packagePlan.targetDpisEnabled || !packagePlan.fontScaleActive) {
            return
        }
        val policy = HookRuntimePolicy.fromSnapshot(snapshot)
        val debugOverride = AppProcessHookInstaller.resolveDebugFontOverrideForPackage(packageName)
        val executionPlan = HookExecutionPlanner.buildPlan(
            HookExecutionPlanner.BuildRequest(
                policy = policy,
                packageName = packageName,
                viewportConfigured = packagePlan.viewportConfigured,
                viewportMode = packagePlan.targetViewportMode,
                fontScaleActive = packagePlan.fontScaleActive,
                fontMode = packagePlan.targetFontMode,
                flutterSettingsFontEnabled = packagePlan.flutterSettingsFontEnabled,
                hyperOsNativeFlutterEnabled = packagePlan.hyperOsNativeFlutterFontEnabled,
                hookDomainOverride = packagePlan.hookDomainOverride,
                debugOverride = debugOverride,
            ),
        )
        if (!executionPlan.flutterSettingsEnabled) {
            return
        }
        diagnostics.log(
            android.util.Log.INFO,
            "DPIS flutter-retry proceeding: package=$packageName, " +
                    "classLoader=${classLoader.javaClass.name}, fontPercent=${packagePlan.targetFontScalePercent}, " +
                    "fontMode=${packagePlan.targetFontMode}",
        )
        val attempt = RuntimeBridgeEvents.emitFlutterSupplementAttempt(
            packageName,
            store.packageConfigOwnerUserId(),
            currentProcessName,
            lifecycleSource.sourceTag,
        )
        val attemptBackend = attempt?.let { identity ->
            (backend as? InstallAttemptAwareHookBackend)?.forInstallAttempt(identity)
        } ?: backend
        val retry = {
            FlutterSettingsFontHookInstaller.retryWithAppClassLoader(
                attemptBackend,
                packageName,
                store,
                executionPlan.fontDomainPlan,
                classLoader,
            )
        }
        val attemptScope = attemptBackend as? InstallAttemptAwareHookBackend
        if (attempt != null && attemptScope != null) {
            attemptScope.withInstallAttemptScope(retry)
        } else {
            retry()
        }
    }

    fun retryTypefaceHooksWithPackageReady(
        store: DpisConfigStore,
        snapshot: ConfigSnapshot,
        packageName: String,
        processName: String,
        lifecycleSource: TypefaceRetryLifecycleSource,
    ) {
        if (HostProcess.isSystemServer(processName, packageName)) {
            return
        }
        val packagePlan = ModulePackagePlan.resolve(snapshot, packageName)
        if (!packagePlan.targetDpisEnabled || !packagePlan.typefaceActive) {
            return
        }
        val attempt = RuntimeBridgeEvents.emitTypefaceSupplementAttempt(
            packageName = packageName,
            ownerUserId = store.packageConfigOwnerUserId(),
            processName = processName,
            source = lifecycleSource.sourceTag,
        )
        val attemptBackend = attempt?.let { identity ->
            (backend as? InstallAttemptAwareHookBackend)?.forInstallAttempt(identity)
        } ?: backend
        val attemptScope = attemptBackend as? InstallAttemptAwareHookBackend
        val retry = {
            AppProcessHookInstaller.installTypefaceHooks(
                attemptBackend,
                packagePlan.packageName,
                store,
                packagePlan.targetTypefaceId,
                openFontLibrary,
            )
        }
        if (attempt != null && attemptScope != null) {
            attemptScope.withInstallAttemptScope(retry)
        } else {
            retry()
        }
    }

    fun retryTypefaceFlutterProbe(
        snapshot: ConfigSnapshot,
        classLoader: ClassLoader?,
        packageName: String?,
    ) {
        if (classLoader == null || packageName == null || HostProcess.isSystemServer(
                currentProcessName,
                packageName
            )
        ) {
            return
        }
        val packagePlan = ModulePackagePlan.resolve(snapshot, packageName)
        if (!packagePlan.targetDpisEnabled || !packagePlan.typefaceActive) {
            return
        }
        installFlutterTypefaceProbe(packagePlan, classLoader)
    }

    // A catalog backend failure must not abort the remaining package-ready replay.
    @Suppress("TooGenericExceptionCaught")
    private fun installFlutterTypefaceProbe(
        packagePlan: ModulePackagePlan,
        classLoader: ClassLoader,
    ) {
        val packageName = packagePlan.packageName ?: return
        val fontLibrary =
            openFontLibraryOrNull(openFontLibrary) { exception ->
                DpisLog.e(
                    "DPIS_FONT Flutter typeface catalog unavailable: package=$packageName, " +
                        "reason=font-library-unavailable",
                    exception,
                )
            }
        FlutterProcessCacheDirectory.withDirectory(
            backend,
            packageName,
        ) { cacheDirectory ->
            val resolved =
                try {
                    HyperOsFlutterFontHookInstaller.resolveTypefaceAsset(
                        packagePlan.targetTypefaceId,
                        fontLibrary,
                        cacheDirectory,
                    )
                } catch (exception: Exception) {
                    HyperOsFlutterFontHookInstaller.clearTypefaceAssetReplacement()
                    DpisLog.e(
                        "DPIS_FONT Flutter typeface probe skipped: package=$packageName, " +
                            "reason=resolution-failed",
                        exception,
                    )
                    return@withDirectory
                }
            if (resolved == null) {
                HyperOsFlutterFontHookInstaller.clearTypefaceAssetReplacement()
                DpisLog.i(
                    "DPIS_FONT Flutter typeface probe skipped: package=$packageName, reason=no-valid-font-candidate",
                )
                return@withDirectory
            }
            resolved.use { asset ->
                if (HyperOsFlutterFontHookInstaller.configureTypefaceAssetReplacement(
                        packageName,
                        asset.file.absolutePath,
                    )
                ) {
                    FlutterSettingsFontHookInstaller.installTypefaceProbe(
                        backend,
                        packageName,
                        classLoader,
                        asset.file.absolutePath,
                    )
                }
            }
        }
    }
}
