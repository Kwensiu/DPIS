package com.dpis.module.quickconfig

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import com.dpis.module.DpisApplication
import com.dpis.module.R
import com.dpis.module.appconfig.AppConfigProcessAction
import com.dpis.module.appconfig.AppConfigSaveHandler
import com.dpis.module.applist.AppListItem
import com.dpis.module.quickconfig.ForegroundAppResolver
import com.dpis.module.applist.InstalledAppCatalogPolicy
import com.dpis.module.config.DpisConfigStore
import com.dpis.module.runtime.hyperos.HyperOsNativeAppDetector
import com.dpis.module.runtime.hyperos.HyperOsNativeProxyFacade
import com.dpis.module.process.ui.ProcessActionHandler
import com.dpis.module.quickconfig.ui.QuickConfigComposeEditor
import com.dpis.module.quickconfig.ui.QuickConfigDiagnosticSession
import com.dpis.module.quickconfig.ui.QuickConfigDialog
import com.dpis.module.quickconfig.ui.QuickConfigPresentation
import com.dpis.module.quickconfig.ui.installQuickConfig
import com.dpis.module.root.RootAccessProbe
import com.dpis.module.runtime.delivery.PackageRuntimeProperties
import com.dpis.module.runtime.delivery.RuntimeConfigDelivery
import com.dpis.module.settings.LocalizedActivity
import com.dpis.module.hooks.SystemScopeCoordinator

import com.dpis.module.process.ui.RestartActionState
import com.dpis.module.process.ui.RestartActionStatePresenter
class QuickConfigActivity : LocalizedActivity() {
    private var restartActionState = RestartActionState()
    private var restartActionPresenter: RestartActionStatePresenter? = null
    private val appConfigSaveHandler = AppConfigSaveHandler()
    private val processActionHandler = ProcessActionHandler(
        this,
        ProcessActionHandler.BeforeTargetLaunch { packageName ->
            syncRuntimePropertiesForTargetLaunch(packageName)
        },
        { actionLabel, appLabel, onConfirm ->
            presentation?.show(
                QuickConfigDialog.ProcessAction(actionLabel, appLabel) { onConfirm.run() },
            )
        },
        { restartActionState },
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
            persistCurrentConfig = { item -> editor.saveCurrentForDiagnostic(item) },
            syncRuntimeForLaunch = { packageName -> syncRuntimePropertiesForTargetLaunch(packageName) },
        )
        editor = QuickConfigComposeEditor(
            this,
            appConfigSaveHandler,
            systemScopeCoordinator,
            onProcessAction = { item, action -> executeDialogProcessAction(item, action) },
            onStartDiagnostic = { item, draft -> diagnostics.start(item, draft) },
        )

        val retainedState = lastCustomNonConfigurationInstance as? QuickConfigRetainedState
        restartActionState = retainedState?.restartActionState ?: RestartActionState()
        if (retainedState != null) {
            editor.restore(retainedState.editorSession)
            attachRestartActionPresenter()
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
        attachRestartActionPresenter()
    }

    override fun onRetainCustomNonConfigurationInstance(): Any? {
        val editorSession = editor.retain() ?: return null
        return QuickConfigRetainedState(editorSession, restartActionState)
    }

    private fun openUsageAccessSettings() {
        val packageSettings = Intent(
            Settings.ACTION_USAGE_ACCESS_SETTINGS,
            Uri.parse("package:$packageName"),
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
        restartActionPresenter?.let(restartActionState::detach)
        restartActionPresenter = null
        diagnostics.onDestroy()
        super.onDestroy()
    }

    @Suppress("deprecation")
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
        val store = hookConfigStore ?: return null
        val deadline = System.nanoTime() + 12_000_000_000L
        val viewport = ViewportPropertySyncer.syncTargetForRestart(packageName, store, deadline)
        if (!viewport.success) return getString(
            if (viewport.timedOut) R.string.restart_scope_sync_timeout
            else R.string.restart_scope_sync_failed,
        )
        val font = FontRuntimePropertySyncer.syncTargetForRestart(packageName, store, deadline)
        if (!font.success) return getString(
            if (font.timedOut) R.string.restart_scope_sync_timeout
            else R.string.restart_scope_sync_failed,
        )
        return null
    }

    private fun attachRestartActionPresenter() {
        val presenter = RestartActionStatePresenter(this, restartActionState)
        restartActionPresenter = presenter
        restartActionState.attach(presenter)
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

    companion object {
        private const val EXTRA_PACKAGE_NAME = "com.dpis.module.extra.QUICK_CONFIG_PACKAGE"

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
