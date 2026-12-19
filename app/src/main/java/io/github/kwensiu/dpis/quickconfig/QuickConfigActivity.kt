package io.github.kwensiu.dpis.quickconfig

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.net.toUri
import io.github.kwensiu.dpis.DpisApplication
import io.github.kwensiu.dpis.R
import io.github.kwensiu.dpis.appconfig.AppConfigSaveHandler
import io.github.kwensiu.dpis.applist.AppListItem
import io.github.kwensiu.dpis.quickconfig.ForegroundAppResolver
import io.github.kwensiu.dpis.applist.InstalledAppCatalogPolicy
import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.runtime.hyperos.HyperOsNativeAppDetector
import io.github.kwensiu.dpis.quickconfig.ui.QuickConfigComposeEditor
import io.github.kwensiu.dpis.quickconfig.ui.QuickConfigDiagnosticHost
import io.github.kwensiu.dpis.quickconfig.ui.QuickConfigProcessActionHost
import io.github.kwensiu.dpis.quickconfig.ui.QuickConfigRuntimeHost
import io.github.kwensiu.dpis.quickconfig.ui.QuickConfigPresentation
import io.github.kwensiu.dpis.quickconfig.ui.installQuickConfig
import io.github.kwensiu.dpis.root.RootAccessProbe
import io.github.kwensiu.dpis.settings.LocalizedActivity
import io.github.kwensiu.dpis.hooks.SystemScopeCoordinator

class QuickConfigActivity : LocalizedActivity() {
    private val appConfigSaveHandler = AppConfigSaveHandler()
    private val systemScopeCoordinator = SystemScopeCoordinator(createSystemScopeHost())
    internal var presentation: QuickConfigPresentation? = null
    private lateinit var runtimeHost: QuickConfigRuntimeHost
    private lateinit var processActionHost: QuickConfigProcessActionHost
    private lateinit var diagnostics: QuickConfigDiagnosticHost
    private lateinit var editor: QuickConfigComposeEditor
    private val saveFeedbackDiagnosticLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            diagnostics.handleSaveFeedbackDiagnosticResult(result.resultCode, result.data)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        presentation = QuickConfigPresentation()
        installQuickConfig(presentation!!)
        runtimeHost = QuickConfigRuntimeHost(this)
        processActionHost = QuickConfigProcessActionHost(this, runtimeHost)
        diagnostics = QuickConfigDiagnosticHost(
            this,
            runtimeHost,
            persistCurrentConfig = { item -> editor.saveCurrentForDiagnostic(item) },
        )
        editor = QuickConfigComposeEditor(
            this,
            appConfigSaveHandler,
            systemScopeCoordinator,
            runtimeHost,
            onProcessAction = processActionHost::execute,
            onStartDiagnostic = diagnostics::start,
        )

        @Suppress("DEPRECATION")
        val retainedSession = lastCustomNonConfigurationInstance as QuickConfigEditorSession?
        if (retainedSession != null) {
            editor.restore(retainedSession)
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

    @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
    override fun onRetainCustomNonConfigurationInstance(): Any? = editor.retain()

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
        diagnostics.onDestroy()
        super.onDestroy()
    }

    internal fun launchSaveFeedbackDiagnosticPicker(intent: Intent) {
        saveFeedbackDiagnosticLauncher.launch(intent)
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

    internal fun showToast(messageResId: Int, vararg formatArgs: Any?) {
        val message = if (formatArgs.isEmpty()) getText(messageResId) else getString(messageResId, *formatArgs)
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    companion object {
        private const val EXTRA_PACKAGE_NAME = "io.github.kwensiu.dpis.extra.QUICK_CONFIG_PACKAGE"

        @JvmStatic
        fun createIntent(context: Context?, packageName: String?): Intent {
            val intent = Intent().setClass(context!!, QuickConfigActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (!packageName.isNullOrBlank()) {
                intent.putExtra(EXTRA_PACKAGE_NAME, packageName)
            }
            return intent
        }
    }
}
