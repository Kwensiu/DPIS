package io.github.kwensiu.dpis.quickconfig

import io.github.kwensiu.dpis.SourceSmokeTestPaths
import org.junit.Assert
import org.junit.Test
import java.io.IOException

class QuickConfigSourceSmokeTest {
    @Test
    @Throws(IOException::class)
    fun manifestDeclaresQuickSettingsTileAndUsageStatsPermission() {
        val manifest: String = read("src/main/AndroidManifest.xml")

        Assert.assertTrue(manifest.contains("android.permission.PACKAGE_USAGE_STATS"))
        Assert.assertTrue(manifest.contains("android:name=\".quickconfig.QuickConfigActivity\""))
        Assert.assertTrue(manifest.contains("android:taskAffinity=\"\""))
        Assert.assertTrue(manifest.contains("@style/Theme.Dpis.QuickConfig"))
        Assert.assertTrue(manifest.contains("android:name=\".quickconfig.QuickConfigTileService\""))
        Assert.assertTrue(manifest.contains("android:icon=\"@drawable/ic_quick_config_24\""))
        Assert.assertTrue(manifest.contains("android.permission.BIND_QUICK_SETTINGS_TILE"))
        Assert.assertTrue(manifest.contains("android.service.quicksettings.action.QS_TILE"))
    }

    @Test
    @Throws(IOException::class)
    fun quickConfigOpensEditorForResolvedForegroundPackage() {
        val activity: String = read("src/main/java/io/github/kwensiu/dpis/quickconfig/QuickConfigActivity.kt")
        val editor: String =
            read("src/main/java/io/github/kwensiu/dpis/quickconfig/ui/QuickConfigComposeEditor.kt")

        // Activity wiring requires an Android runtime; target selection is covered by QuickConfigTargetDecisionTest.
        Assert.assertTrue(activity.contains("EXTRA_PACKAGE_NAME"))
        Assert.assertTrue(activity.contains("ForegroundAppResolver.resolve(this)"))
        Assert.assertTrue(activity.contains("installQuickConfig(presentation!!)"))
        Assert.assertTrue(editor.contains("EditorPresentationFactory.create("))
        Assert.assertTrue(activity.contains("InstalledAppCatalogPolicy.createAppListItem("))
    }

    @Test
    @Throws(IOException::class)
    fun quickConfigRequestsUsageAccessWhenTargetIsUnavailable() {
        val activity: String = read("src/main/java/io/github/kwensiu/dpis/quickconfig/QuickConfigActivity.kt")

        Assert.assertTrue(activity.contains("QuickConfigTargetDecision.decide("))
        Assert.assertTrue(activity.contains("Settings.ACTION_USAGE_ACCESS_SETTINGS"))
        Assert.assertTrue(activity.contains("Uri.parse(\"package:${'$'}packageName\")"))
        Assert.assertTrue(activity.contains("Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)"))
    }

    @Test
    @Throws(IOException::class)
    fun quickConfigUsesSheetChromeForEditorContent() {
        val content: String =
            read("src/main/java/io/github/kwensiu/dpis/quickconfig/ui/QuickConfigContent.kt")
        val styles: String = read("src/main/res/values/styles.xml")

        Assert.assertTrue(content.contains("SheetVisualChrome()"))
        Assert.assertFalse(content.contains("extraTopPadding = 12.dp"))
        Assert.assertTrue(content.contains("AppConfigEditorContent(state = state)"))
        Assert.assertTrue(content.contains("AppHookChainEditorPage(state = state)"))
        Assert.assertFalse(content.contains("startFeedbackDiagnostic"))
        Assert.assertTrue(content.contains("contentAlignment = Alignment.BottomCenter"))
        Assert.assertTrue(content.contains("RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)"))
        Assert.assertTrue(styles.contains("Theme.Dpis.QuickConfig"))
        Assert.assertTrue(styles.contains("android:windowIsTranslucent"))
    }

    @Test
    @Throws(IOException::class)
    fun quickSettingsTileOpensQuickConfigActivity() {
        val tile: String =
            read("src/main/java/io/github/kwensiu/dpis/quickconfig/QuickConfigTileService.kt")

        Assert.assertTrue(tile.contains("QuickConfigActivity.createIntent("))
        Assert.assertTrue(tile.contains("startActivityAndCollapse"))
    }

    @Test
    @Throws(IOException::class)
    fun quickConfigRoutesSheetActionsToExistingRuntimeSemantics() {
        val activity: String = read("src/main/java/io/github/kwensiu/dpis/quickconfig/QuickConfigActivity.kt")
        val editor: String =
            read("src/main/java/io/github/kwensiu/dpis/quickconfig/ui/QuickConfigComposeEditor.kt")
        val runtimeHost: String =
            read("src/main/java/io/github/kwensiu/dpis/quickconfig/ui/QuickConfigRuntimeHost.kt")
        val processHost: String =
            read("src/main/java/io/github/kwensiu/dpis/quickconfig/ui/QuickConfigProcessActionHost.kt")

        Assert.assertTrue(editor.contains("ComposeAppEditorSaveWorkflow("))
        Assert.assertTrue(editor.contains("AppConfigEditorPersister("))
        Assert.assertTrue(editor.contains("DpisApplication::isXposedConfigReady"))
        Assert.assertTrue(editor.contains("runtimeHost.setDpisEnabled(currentItem.packageName, enabled)"))
        Assert.assertTrue(editor.contains("runtimeHost.publishAfterSave(item.packageName, onRuntimeSyncComplete)"))
        Assert.assertFalse(editor.contains("PackageRuntimeProperties.shared"))
        Assert.assertFalse(editor.contains("RuntimeConfigDelivery."))
        Assert.assertFalse(activity.contains("setDpisEnabled(packageName: String?"))
        Assert.assertFalse(activity.contains("publishAfterSave(packageName: String"))
        Assert.assertFalse(activity.contains("PackageRuntimeProperties."))
        Assert.assertFalse(activity.contains("RuntimeConfigDelivery."))
        Assert.assertTrue(runtimeHost.contains("DpisApplication.isXposedConfigReady()"))
        Assert.assertTrue(runtimeHost.contains("store.setTargetDpisEnabled(targetPackageName, enabled)"))
        Assert.assertTrue(runtimeHost.contains("PackageRuntimeProperties.shared.syncAfterSaveAsync(targetPackageName, store)"))
        Assert.assertTrue(runtimeHost.contains("RuntimeConfigDelivery.publishLocalSnapshotAfterSave()"))
        Assert.assertTrue(runtimeHost.contains("fun syncRuntimePropertiesForTargetLaunch(packageName: String?)"))
        Assert.assertTrue(editor.contains("WechatDpiEditor.applyAfterPersist("))
        Assert.assertTrue(editor.contains("draft.wechatDpiInput"))
        Assert.assertTrue(editor.contains("activity.hookConfigStore"))
        Assert.assertFalse(editor.contains("syncHyperOsNativeProxy"))
        Assert.assertTrue(editor.contains("scopeCoordinator.requestScope("))
        Assert.assertTrue(editor.contains("requestScopeAfterSave(item)"))
        Assert.assertTrue(editor.contains("editorSession = current.withScopeSelected(true)"))
        Assert.assertTrue(activity.contains("onProcessAction = processActionHost::execute"))
        Assert.assertTrue(processHost.contains("hyperOsNativeProxy.runAfterOptionalRestartPrepare("))
        Assert.assertTrue(processHost.contains("processActionHandler.execute(item, processAction)"))
        Assert.assertFalse(activity.contains("HyperOsNativeProxyFacade"))
        Assert.assertFalse(activity.contains("ProcessActionHandler"))
        Assert.assertFalse(activity.contains("quick_config_open_main_for_advanced"))
        Assert.assertFalse(activity.contains("showMainAppToast"))
    }

    @Test
    @Throws(IOException::class)
    fun quickConfigKeepsFeedbackDiagnosticSemanticsAvailable() {
        val activity: String = read("src/main/java/io/github/kwensiu/dpis/quickconfig/QuickConfigActivity.kt")
        val editor: String =
            read("src/main/java/io/github/kwensiu/dpis/quickconfig/ui/QuickConfigComposeEditor.kt")
        val diagnostics: String =
            read("src/main/java/io/github/kwensiu/dpis/quickconfig/ui/QuickConfigDiagnosticSession.kt")
        val diagnosticHost: String =
            read("src/main/java/io/github/kwensiu/dpis/quickconfig/ui/QuickConfigDiagnosticHost.kt")

        Assert.assertTrue(diagnostics.contains("Coordinator(createHost())"))
        Assert.assertTrue(editor.contains("onStartDiagnostic(currentItem, draft)"))
        Assert.assertTrue(diagnostics.contains("Coordinator.Request.fromPersisted("))
        Assert.assertTrue(diagnostics.contains("QuickConfigDialog.FeedbackStart("))
        Assert.assertTrue(diagnostics.contains("QuickConfigDialog.EnableLogs"))
        Assert.assertTrue(diagnosticHost.contains("areLogsEnabled = { LogGate.isEnabled(activity) }"))
        Assert.assertTrue(diagnosticHost.contains("enableLogs = { LogGate.enable(activity) }"))
        Assert.assertFalse(activity.contains("LogGate."))
        Assert.assertFalse(diagnostics.contains("LogGate."))
        Assert.assertTrue(editor.contains("QuickConfigDialog.Message("))
        Assert.assertFalse(activity.contains("MaterialAlertDialogBuilder"))
        Assert.assertTrue(diagnostics.contains("PackagingDialog.show(activity)"))
        Assert.assertTrue(diagnostics.contains("ResultSheet("))
        Assert.assertTrue(diagnostics.contains("showPackagingDialog()"))
        Assert.assertTrue(diagnostics.contains("showResultSheet(built)"))
        Assert.assertTrue(editor.contains("saveCurrentForDiagnostic"))
        Assert.assertFalse(activity.contains("dialog_feedback_diagnostic_button);\n        if (feedbackDiagnosticButton != null)"))
    }

    @Test
    @Throws(IOException::class)
    fun quickConfigTileUsesDedicatedDisplaySettingsIcon() {
        val tileIcon: String = read("src/main/res/drawable/ic_quick_config_24.xml")

        Assert.assertTrue(tileIcon.contains("android:viewportWidth=\"960\""))
        Assert.assertTrue(tileIcon.contains("M300,550v20"))
    }

    @Test
    @Throws(IOException::class)
    fun quickConfigKeepsItsTranslucentActivityBackdropTransparent() {
        val content: String =
            read("src/main/java/io/github/kwensiu/dpis/quickconfig/ui/QuickConfigContent.kt")
        val theme: String = read("src/main/java/io/github/kwensiu/dpis/ui/design/ComposeDesignSystem.kt")

        Assert.assertTrue(content.contains("transparentWindowBackground = true"))
        Assert.assertTrue(theme.contains("transparentWindowBackground: Boolean = false"))
        Assert.assertTrue(theme.contains("Color.Transparent.toArgb()"))
    }

    companion object {
        @Throws(IOException::class)
        private fun read(relativePath: String?): String {
            return SourceSmokeTestPaths.read(relativePath)
        }
    }
}
