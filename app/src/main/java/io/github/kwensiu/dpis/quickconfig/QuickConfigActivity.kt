package io.github.kwensiu.dpis.quickconfig

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.core.net.toUri
import io.github.kwensiu.dpis.DpisApplication
import io.github.kwensiu.dpis.R
import io.github.kwensiu.dpis.appconfig.AppConfigProcessAction
import io.github.kwensiu.dpis.appconfig.AppConfigSaveHandler
import io.github.kwensiu.dpis.applist.AppListItem
import io.github.kwensiu.dpis.quickconfig.ForegroundAppResolver
import io.github.kwensiu.dpis.applist.InstalledAppCatalogPolicy
import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.runtime.hyperos.HyperOsNativeAppDetector
import io.github.kwensiu.dpis.runtime.hyperos.HyperOsNativeProxyFacade
import io.github.kwensiu.dpis.process.ui.ProcessActionHandler
import io.github.kwensiu.dpis.quickconfig.ui.QuickConfigComposeEditor
import io.github.kwensiu.dpis.quickconfig.ui.QuickConfigDiagnosticSession
import io.github.kwensiu.dpis.quickconfig.ui.QuickConfigDialog
import io.github.kwensiu.dpis.quickconfig.ui.QuickConfigPresentation
import io.github.kwensiu.dpis.quickconfig.ui.installQuickConfig
import io.github.kwensiu.dpis.root.RootAccessProbe
import io.github.kwensiu.dpis.runtime.delivery.PackageRuntimeProperties
import io.github.kwensiu.dpis.runtime.delivery.RuntimeConfigDelivery
import io.github.kwensiu.dpis.settings.LocalizedActivity
import io.github.kwensiu.dpis.hooks.SystemScopeCoordinator

class QuickConfigActivity : LocalizedActivity() {
    private val appConfigSaveHandler = AppConfigSaveHandler()
    private val runtimeHost = io.github.kwensiu.dpis.quickconfig.ui.QuickConfigRuntimeHost(this)
    private val processActionHandler = ProcessActionHandler(
        this,
        { packageName ->
            syncRuntimePropertiesForTargetLaunch(packageName)
        },
        { actionLabel, appLabel, onConfirm, onCancel ->
            val currentPresentation = presentation
            if (currentPresentation == null) {
                onCancel.run()
            } else {
                currentPresentation.show(
                    QuickConfigDialog.ProcessAction(
                        actionLabel,
                        appLabel,
                        onConfirm = { onConfirm.run() },
                        onCancel = { onCancel.run() },
                    ),
                )
            }
        },
    )
    private val systemScopeCoordinator = SystemScopeCoordinator(createSystemScopeHost())
    private val hyperOsNativeProxy = HyperOsNativeProxyFacade(
        this,
        { showToast(it) },
        { runOnUiThread(it) },
    )
    internal var presentation: QuickConfigPresentation? = null
    private lateinit var editor: QuickConfigComposeEditor
    private lateinit var diagnostics: QuickConfigDiagnosticSession

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        presentation = QuickConfigPresentation()
        installQuickConfig(presentation!!)
        diagnostics = QuickConfigDiagnosticSession(
            this,
            syncRuntimeForLaunch = { packageName -> syncRuntimePropertiesForTargetLaunch(packageName) },
            currentDraft = { if (::editor.isInitialized) editor.currentDraft() else null },
        )
        editor = QuickConfigComposeEditor(
            this,
            appConfigSaveHandler,
            systemScopeCoordinator,
            runtimeHost,
            onProcessAction = { item, action -> executeDialogProcessAction(item, action) },
            onStartDiagnostic = { item, draft -> diagnostics.start(item, draft) },
        )

        @Suppress("DEPRECATION")
        val retainedState = lastCustomNonConfigurationInstance as? QuickConfigEditorSession
        if (retainedState != null) {
            editor.restore(retainedState)
            return
        }

        val explicitPackageName = intent.getStringExtra(EXTRA_PACKAGE_NAME)
        val usageAccessGranted = ForegroundAppResolver.hasUsageAccess(this)
        val targetDecision = QuickConfigTargetDecision.decide(
            explicitPackageName,
            usageAccessGranted,
            if (usageAccessGranted) ForegroundAppResolver.resolve(this) else null,
        )
        if (targetDecision.kind == QuickConfigTargetDecision.Kind.REQUEST_USAGE_ACCESS) {
            openUsageAccessSettings()
            finish()
            return
        }
        val packageName = targetDecision.packageName
        val item = if (packageName != null) createItem(packageName) else null
        if (item == null) {
            Toast.makeText(this, R.string.quick_config_target_unavailable, Toast.LENGTH_SHORT)
                .show()
            finish()
            return
        }
        editor.open(item)
    }

    @Deprecated("Use a ViewModel to retain state across configuration changes.")
    override fun onRetainCustomNonConfigurationInstance(): Any? = editor.retain()

    private fun openUsageAccessSettings() {
        val packageSettings = Intent(
            Settings.ACTION_USAGE_ACCESS_SETTINGS,
            "package:$packageName".toUri(),
        )
        try {
            startActivity(packageSettings)
        } catch (_: ActivityNotFoundException) {
            try {
                startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
            } catch (_: ActivityNotFoundException) {
                Toast.makeText(this, R.string.quick_config_target_unavailable, Toast.LENGTH_SHORT)
                    .show()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        RootAccessProbe.refreshAsync(null)
        diagnostics.onResume()
    }

    override fun onStop() {
        diagnostics.onStop()
        super.onStop()
    }

    override fun onDestroy() {
        diagnostics.onDestroy()
        super.onDestroy()
    }

    @Deprecated("Use Activity Result APIs for type-safe result handling.")
    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        diagnostics.handleActivityResult(requestCode, resultCode, data)
    }

    private fun createItem(packageName: String): AppListItem? {
        try {
            val packageManager = packageManager
            val applicationInfo = packageManager.getApplicationInfo(packageName, 0)
            val label = packageManager.getApplicationLabel(applicationInfo).toString()
            val icon = applicationInfo.loadIcon(packageManager)
            val systemApp = (applicationInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0 &&
                (applicationInfo.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) == 0
            return InstalledAppCatalogPolicy.createAppListItem(
                hookConfigStore,
                loadScopePackages(),
                DpisApplication.xposedService != null,
                label,
                packageName,
                systemApp,
                HyperOsNativeAppDetector.isNativeProxyCandidate(applicationInfo),
                true,
                icon,
            )
        } catch (_: PackageManager.NameNotFoundException) {
            return null
        } catch (_: RuntimeException) {
            return null
        }
    }

    private fun loadScopePackages(): Set<String> {
        val service = DpisApplication.xposedService ?: return emptySet()
        return try {
            HashSet(service.scope)
        } catch (_: RuntimeException) {
            emptySet()
        }
    }

    private fun createSystemScopeHost(): SystemScopeCoordinator.Host =
        object : SystemScopeCoordinator.Host {
            override fun showToast(messageResId: Int, vararg formatArgs: Any?) =
                this@QuickConfigActivity.showToast(messageResId, *formatArgs)

            override fun requestAppsLoad() {
            }

            override fun runOnUiThread(runnable: Runnable) {
                this@QuickConfigActivity.runOnUiThread(runnable)
            }
        }

    internal val isSystemHookEnabled: Boolean
        get() {
            val store = hookConfigStore
            return store != null && store.isSystemServerHooksEnabled()
        }

    internal val hookConfigStore: DpisConfigStore?
        get() = DpisApplication.getActiveHookConfigStore(this)

    internal fun publishAfterSave(packageName: String, onPublished: (Boolean) -> Unit) {
        PackageRuntimeProperties.shared.syncAfterSaveAsync(packageName, hookConfigStore) { synced ->
            runOnUiThread { if (!isFinishing && !isDestroyed) onPublished(synced) }
        }
        RuntimeConfigDelivery.publishLocalSnapshotAfterSave()
    }

    private fun syncRuntimePropertiesForTargetLaunch(packageName: String?): String? {
        if (packageName.isNullOrBlank()) return null
        RuntimeConfigDelivery.publishLocalSnapshotAfterSave()
        val store = hookConfigStore ?: return getString(R.string.process_action_sync_failed)
        val deadline = System.nanoTime() + PRE_LAUNCH_SYNC_TIMEOUT_NANOS
        val result = PackageRuntimeProperties.shared.syncForLaunch(packageName, store, deadline)
        return if (result.success) {
            null
        } else {
            getString(
                if (result.timedOut) R.string.process_action_sync_timeout
                else R.string.process_action_sync_failed,
            )
        }
    }

    internal fun resolvePackageVersionName(packageName: String?): String? {
        if (packageName.isNullOrBlank()) {
            return ""
        }
        return try {
            packageManager.getPackageInfo(packageName, 0).versionName
        } catch (_: PackageManager.NameNotFoundException) {
            ""
        }
    }

    private fun executeDialogProcessAction(
        item: AppListItem?,
        action: AppConfigProcessAction,
    ) {
        // Re-prepare before restart because APK updates can stale the bind mount.
        hyperOsNativeProxy.runAfterOptionalRestartPrepare(
            item,
            hookConfigStore,
            action == AppConfigProcessAction.RESTART,
        ) {
            executeDialogProcessActionAfterHyperOsProxyReady(item, action)
        }
    }

    private fun executeDialogProcessActionAfterHyperOsProxyReady(
        item: AppListItem?,
        action: AppConfigProcessAction,
    ) {
        val mappedAction = when (action) {
            AppConfigProcessAction.START -> ProcessActionHandler.Action.START
            AppConfigProcessAction.RESTART -> ProcessActionHandler.Action.RESTART
            AppConfigProcessAction.STOP -> ProcessActionHandler.Action.STOP
        }
        if (item != null) {
            processActionHandler.execute(item, mappedAction)
        }
    }

    internal fun showToast(messageResId: Int, vararg formatArgs: Any?) {
        val message = if (formatArgs.isEmpty()) getText(messageResId) else getString(messageResId, *formatArgs)
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    internal fun showToastMessage(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    companion object {
        private const val EXTRA_PACKAGE_NAME = "io.github.kwensiu.dpis.extra.QUICK_CONFIG_PACKAGE"
        private const val PRE_LAUNCH_SYNC_TIMEOUT_NANOS = 12_000_000_000L

        @JvmStatic
        fun createIntent(context: Context?, packageName: String?): Intent {
            val intent = Intent(context, QuickConfigActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (!packageName.isNullOrBlank()) {
                intent.putExtra(EXTRA_PACKAGE_NAME, packageName)
            }
            return intent
        }
    }
}
