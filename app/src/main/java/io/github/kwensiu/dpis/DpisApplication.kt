package io.github.kwensiu.dpis

import android.app.Application
import android.content.Context
import android.content.res.Configuration
import android.os.Handler
import android.os.Looper
import io.github.kwensiu.dpis.appconfig.XposedConfigReadiness
import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.config.RuntimeConfigSnapshotPublisher
import io.github.kwensiu.dpis.diagnostics.DiagnosticPackageCache
import io.github.kwensiu.dpis.diagnostics.DpisAppLogStore
import io.github.kwensiu.dpis.diagnostics.DpisLog
import io.github.kwensiu.dpis.diagnostics.DpisLog.AppLogSink
import io.github.kwensiu.dpis.fonts.library.store.LibraryStoreFactory
import io.github.kwensiu.dpis.fonts.library.store.TypefaceCatalogCache.preload
import io.github.kwensiu.dpis.onboarding.OnboardingCoordinator
import io.github.kwensiu.dpis.onboarding.OnboardingStore
import io.github.kwensiu.dpis.process.ui.RestartActionNotifications
import io.github.kwensiu.dpis.root.RootAccessProbe
import io.github.kwensiu.dpis.runtime.ConfigStoreFactory
import io.github.kwensiu.dpis.runtime.delivery.RuntimeConfigDelivery
import io.github.kwensiu.dpis.runtime.delivery.RuntimePropertyInstallCleanup
import io.github.kwensiu.dpis.runtime.delivery.RuntimePropertyRecoveryCoordinator
import io.github.kwensiu.dpis.runtime.hyperos.HyperOsNativeProxyAssetExporter
import io.github.kwensiu.dpis.updates.ui.UpdatePackageInstaller
import io.github.kwensiu.dpis.settings.ThemeModeStore
import io.github.kwensiu.dpis.ui.design.ColorSchemeFactory
import com.google.android.material.color.DynamicColors
import androidx.compose.ui.graphics.Color
import io.github.libxposed.service.XposedService
import io.github.libxposed.service.XposedServiceHelper
import io.github.libxposed.service.XposedServiceHelper.OnServiceListener
import java.util.concurrent.CopyOnWriteArraySet
import java.util.function.Consumer
import kotlin.concurrent.Volatile

class DpisApplication : Application(), OnServiceListener {
    interface ServiceStateListener {
        fun onServiceStateChanged()
    }

    var xposedSelfLoadedByLegacyConstructorHook: Boolean = false


    private val rootStateListener = Consumer<RootAccessProbe.Result> { result ->
        if (result.status == RootAccessProbe.Status.AVAILABLE) {
            Handler(Looper.getMainLooper()).post { onRootAccessDetected() }
        } else {
            Handler(Looper.getMainLooper()).post { notifyServiceStateChanged() }
        }
    }

    override fun onCreate() {
        super.onCreate()
        instance = this
        RuntimePropertyRecoveryCoordinator.initialize(this)
        RootAccessProbe.addStateListener(rootStateListener)
        val appLogStore = DpisAppLogStore(this)
        DpisLog.setAppLogSink(AppLogSink { level: String?, message: String? ->
            appLogStore.record(
                level,
                message
            )
        })
        DpisLog.i("app process started")
        prewarmThemePalette()
        DynamicColors.applyToActivitiesIfAvailable(this)
        HyperOsNativeProxyAssetExporter.exportBundledNativeProxyLibrary(
            this,
            HyperOsNativeProxyAssetExporter.Logger { msg: String?, throwable: Throwable? ->
                DpisLog.e(
                    msg,
                    throwable
                )
            })
        // Migrate the private catalog before remote config mirroring can touch the old XML.
        LibraryStoreFactory.createLocalFontLibraryStore(this)
        preload(this)
        configStore = ConfigStoreFactory.createLocalModuleConfigStore(this)
        migrateLocalConfigStore(configStore)
        val initializedStore: DpisConfigStore? = configStore
        if (initializedStore == null) {
            DpisLog.e(
                "app config store initialization returned null",
                IllegalStateException("config store unavailable")
            )
        } else {
            DpisLog.setLoggingEnabled(initializedStore.isGlobalLogEnabled())
            if (hasCompletedOnboarding()) {
                initializeRootRuntime(initializedStore)
            }
        }
        XposedServiceHelper.registerListener(this)
        runStartupCacheMaintenance(initializedStore?.diagnosticCacheRetentionDays)
    }

    private fun runStartupCacheMaintenance(diagnosticRetentionDays: Int?) {
        // Clear stale notification/download state before an Activity can start a new action.
        runStartupCacheTask("scope_notification") {
            RestartActionNotifications.clearStaleScopeStopProgressNotification(this)
            null
        }
        runStartupCacheTask("update") {
            UpdatePackageInstaller.clearStaleUpdateCache(this, UPDATE_CACHE_STARTUP_MAX_AGE_MS)
            null
        }
        // Queue expiry before any cache page snapshot can read the old entries.
        DiagnosticPackageCache.fileOperationsExecutor.execute {
            when (diagnosticRetentionDays) {
                null -> DpisLog.w("startup_cache task=diagnostic status=skipped reason=config_unavailable")
                DiagnosticPackageCache.FOREVER ->
                    DpisLog.i("startup_cache task=diagnostic status=skipped reason=forever")
                else -> runStartupCacheTask("diagnostic") {
                    val deleted = DiagnosticPackageCache().deleteExpired(cacheDir, diagnosticRetentionDays)
                    "retention_days=$diagnosticRetentionDays deleted=$deleted"
                }
            }
        }
    }

    private inline fun runStartupCacheTask(
        task: String,
        check: () -> String?,
    ) {
        DpisLog.i("startup_cache task=$task status=started")
        try {
            val detail = check()
            val result = "startup_cache task=$task status=checked"
            DpisLog.i(if (detail == null) result else "$result $detail")
        } catch (failure: RuntimeException) {
            DpisLog.e("startup_cache task=$task status=failed", failure)
        }
    }

    private fun prewarmThemePalette() {
        Thread({
            runCatching {
                val appearance = ThemeModeStore.getAppearance(this)
                val seedColor = if (
                    appearance.dynamicColorEnabled &&
                    android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S
                ) {
                    Color(getColor(android.R.color.system_accent1_500))
                } else {
                    ColorSchemeFactory.seedColor(appearance.themeColor)
                }
                val systemDarkTheme =
                    resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
                        Configuration.UI_MODE_NIGHT_YES
                ColorSchemeFactory.prewarm(
                    seedColor = seedColor,
                    darkTheme = ThemeModeStore.isDarkTheme(this, systemDarkTheme),
                    paletteStyle = appearance.paletteStyle,
                    requestedSpecification = appearance.colorSpecification,
                )
            }.onFailure {
                DpisLog.w("Theme palette prewarm failed: $it")
            }
        }, "dpis-theme-palette").apply {
            isDaemon = true
            start()
        }
    }

    private fun hasCompletedOnboarding(): Boolean =
        OnboardingStore(
            getSharedPreferences(OnboardingStore.PREFS_NAME, MODE_PRIVATE),
            OnboardingCoordinator.REQUIRED_TERMS_VERSION,
        ).read().completed

    private fun initializeRootRuntime(store: DpisConfigStore) {
        publishRuntimeConfig(store, xposedService)
        if (!hasCompletedOnboarding() ||
            RootAccessProbe.cachedResult().status != RootAccessProbe.Status.AVAILABLE
        ) {
            return
        }
        RuntimePropertyInstallCleanup.initializeAsync(this, store.packageConfigOwnerUserId(), Runnable {
            RuntimePropertyRecoveryCoordinator.resyncConfiguredTargetsAsync(this, store)
        })
    }

    override fun onServiceBind(service: XposedService) {
        val localStore = ConfigStoreFactory.createLocalModuleConfigStore(this)
        migrateLocalConfigStore(localStore)
        configStore = localStore
        xposedService = service
        DpisLog.setLoggingEnabled(localStore.isGlobalLogEnabled())
        if (hasCompletedOnboarding()) {
            initializeRootRuntime(localStore)
        }
        notifyServiceStateChanged()
    }

    override fun onServiceDied(service: XposedService) {
        configStore = ConfigStoreFactory.createLocalModuleConfigStore(this)
        DpisLog.setLoggingEnabled(configStore!!.isGlobalLogEnabled())
        if (hasCompletedOnboarding() &&
            RootAccessProbe.cachedResult().status == RootAccessProbe.Status.AVAILABLE
        ) {
            RuntimePropertyRecoveryCoordinator.resyncConfiguredTargetsAsync(this, configStore)
        }
        xposedService = null
        notifyServiceStateChanged()
    }

    companion object {
        private val UPDATE_CACHE_STARTUP_MAX_AGE_MS = 24 * 60 * 60 * 1000L

        init {
            RuntimeConfigDelivery.setLocalSnapshotReloader(Runnable { reloadConfigStore() })
        }

        private val SERVICE_STATE_LISTENERS: MutableSet<ServiceStateListener> =
            CopyOnWriteArraySet<ServiceStateListener>()

        @Volatile
        private var instance: DpisApplication? = null

        @Volatile
        private var configStore: DpisConfigStore? = null

        @Volatile
        @JvmStatic
        var xposedService: XposedService? = null
            private set

        @Volatile
        private var xposedSelfLoaded = false

        @JvmStatic
        fun onOnboardingCompleted() {
            val application = instance ?: return
            val store = configStore ?: return
            application.initializeRootRuntime(store)
            notifyServiceStateChanged()
        }

        @JvmStatic
        fun onRootAccessDetected() {
            val application = instance ?: return
            val store = configStore ?: return
            if (application.hasCompletedOnboarding()) {
                application.initializeRootRuntime(store)
            }
            notifyServiceStateChanged()
        }

        @JvmStatic
        fun isOnboardingCompleted(): Boolean = instance?.hasCompletedOnboarding() ?: false

        @JvmStatic
        fun getConfigStore(): DpisConfigStore {
            return configStore!!
        }

        @JvmStatic
        fun markXposedSelfLoaded() {
            xposedSelfLoaded = true
            notifyServiceStateChanged()
        }

        @JvmStatic
        fun isXposedSelfLoaded(): Boolean {
            val application: DpisApplication? = instance
            return xposedSelfLoaded
                    || (application != null && application.xposedSelfLoadedByLegacyConstructorHook)
        }

        @JvmStatic
        fun clearXposedSelfLoadedForTest() {
            xposedSelfLoaded = false
            val application: DpisApplication? = instance
            if (application != null) {
                application.xposedSelfLoadedByLegacyConstructorHook = false
            }
        }

        @JvmStatic
        fun isXposedConfigReady(): Boolean {
            val flavor = BuildConfig.FLAVOR
            val remoteConfigAvailable =
                flavor == XposedConfigReadiness.MODERN_FLAVOR &&
                        ConfigStoreFactory.createRuntimeDeliveryModuleConfigStore(xposedService) != null
            return XposedConfigReadiness.isReady(
                flavor,
                remoteConfigAvailable,
                flavor == XposedConfigReadiness.LEGACY_FLAVOR && isXposedSelfLoaded(),
            )
        }

        @JvmStatic
        fun getActiveHookConfigStore(context: Context?): DpisConfigStore? {
            return selectActiveHookConfigStore(configStore, context) {
                ConfigStoreFactory.createLocalModuleConfigStore(context!!)
            }
        }

        internal fun selectActiveHookConfigStore(
            activeStore: DpisConfigStore?,
            context: Context?,
            createFallback: () -> DpisConfigStore,
        ): DpisConfigStore? {
            if (activeStore != null) {
                return activeStore
            }
            return if (context == null) null else createFallback()
        }

        fun reloadConfigStore() {
            val application: DpisApplication? = instance
            if (application == null) {
                return
            }
            val localStore = ConfigStoreFactory.createLocalModuleConfigStore(application)
            migrateLocalConfigStore(localStore)
            configStore = localStore
            DpisLog.setLoggingEnabled(localStore.isGlobalLogEnabled())
            if (application.hasCompletedOnboarding()) {
                application.initializeRootRuntime(localStore)
            }
            notifyServiceStateChanged()
        }

        @JvmStatic
        fun addServiceStateListener(listener: ServiceStateListener, notifyImmediately: Boolean) {
            SERVICE_STATE_LISTENERS.add(listener)
            if (notifyImmediately) {
                listener.onServiceStateChanged()
            }
        }

        @JvmStatic
        fun removeServiceStateListener(listener: ServiceStateListener?) {
            SERVICE_STATE_LISTENERS.remove(listener)
        }

        private fun notifyServiceStateChanged() {
            for (listener in SERVICE_STATE_LISTENERS) {
                listener.onServiceStateChanged()
            }
        }

        private fun migrateLocalConfigStore(store: DpisConfigStore?) {
            if (store == null) {
                return
            }
            store.migrateLegacyWechatDpi()
            store.migrateLegacyPackageConfigToAggregated()
            store.migratePackageConfigToUserScoped()
        }

        private fun publishRuntimeConfig(from: DpisConfigStore, service: XposedService?) {
            if (service == null) return
            val runtimeStore = ConfigStoreFactory.createRuntimeDeliveryModuleConfigStore(service)
            if (runtimeStore == null) {
                DpisLog.w("Xposed runtime preferences unavailable; local config remains active")
                return
            }
            if (RuntimeConfigSnapshotPublisher.publish(from, runtimeStore)) {
                DpisLog.i(
                    "runtime config projection: source=local, " +
                            "destination=libxposed_remote, result=published",
                )
            } else {
                DpisLog.w("Xposed runtime config publish failed; local config remains active")
            }
        }
    }
}
