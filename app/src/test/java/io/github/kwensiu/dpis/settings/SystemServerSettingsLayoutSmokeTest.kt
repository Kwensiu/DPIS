package io.github.kwensiu.dpis.settings

import io.github.kwensiu.dpis.BuildConfig
import io.github.kwensiu.dpis.DpisApplication
import io.github.kwensiu.dpis.MainActivity
import io.github.kwensiu.dpis.R
import io.github.kwensiu.dpis.SourceSmokeTestPaths

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SystemServerSettingsLayoutSmokeTest {
    @Test
    fun settingsLayoutPlacesLanguageInThemeAndAboutRowsAtBottom() {
        val content = read("src/main/java/io/github/kwensiu/dpis/settings/ui/SettingsWorkspaceContent.kt")
        content.assertContainsAll(
            "R.string.settings_config_backup_label",
            "R.string.settings_language_label",
            "R.string.settings_about_label",
            "R.string.settings_donate_label",
            "R.string.settings_hide_launcher_icon_label",
            "R.string.settings_section_other",
            "R.string.settings_section_about",
        )
        assertInOrder(content, "R.string.settings_theme_settings_title", "R.string.settings_hide_launcher_icon_label", "R.string.settings_language_label")
        assertInOrder(content, "R.string.settings_section_other", "R.string.settings_config_backup_label")
        assertInOrder(content, "R.string.settings_section_about", "R.string.settings_about_label", "R.string.settings_donate_label")
    }

    @Test
    fun aboutAndExperimentalSettingsUseComposeSurfaces() {
        read("src/main/java/io/github/kwensiu/dpis/about/ui/AboutContent.kt").assertContainsAll("R.string.about_title", "versionText", "onOpenSource", "onCheckUpdates", "onOpenFeedback", "onOpenLicenses")
        val experimental = read("src/main/java/io/github/kwensiu/dpis/settings/ui/ExperimentalSettingsContent.kt")
        experimental.assertContainsAll(
            "SecondaryPageScaffold(",
            "R.string.settings_experimental_title",
            "R.string.settings_debug_agent_adapter_label",
            "R.string.settings_mcp_agent_adapter_label",
            "configStore.isDebugAgentAdapterEnabled",
            "configStore.isMcpAgentAdapterEnabled",
        )
        experimental.assertNotContainsAll("row_flutter_font_hook", "row_flutter_settings_font_hook", "row_hyperos_flutter_font_hook", "experimental_ttc_import_row", "item_settings_switch")
        read("src/main/java/io/github/kwensiu/dpis/settings/ExperimentalSettingsActivity.kt").apply {
            assertContainsAll("installExperimentalSettings()")
            assertNotContainsAll("setFlutterFontHookEnabled", "setFlutterSettingsFontHookEnabled", "setHyperOsFlutterFontHookEnabled")
        }
        val strings = read("src/main/res/values/strings.xml")
        strings.assertContainsAll("settings_section_other", "settings_section_about", "settings_experimental_title", "settings_debug_agent_adapter_label", "settings_mcp_agent_adapter_label", "settings_about_label", "settings_donate_label", "settings_config_backup_label", "settings_hide_launcher_icon_label", "about_source_url", "about_releases_url", "about_issues_url", "open_source_license", "open_source_license_settings_description")
        read("src/main/res/values-zh-rCN/strings.xml").assertContainsAll("settings_debug_agent_adapter_label", "settings_mcp_agent_adapter_label")
        read("src/main/AndroidManifest.xml").assertContainsAll(".settings.ExperimentalSettingsActivity")
    }

    @Test
    fun notificationSettingsAreReachableFromPhoneAndWearSettings() {
        val settings = read("src/main/java/io/github/kwensiu/dpis/settings/ui/SettingsWorkspaceContent.kt")
        val wearSettings = read("src/main/java/io/github/kwensiu/dpis/ui/wear/WearWorkspaceContent.kt")
        val session = read("src/main/java/io/github/kwensiu/dpis/settings/ui/SettingsWorkspaceSession.kt")
        val navigator = read("src/main/java/io/github/kwensiu/dpis/ui/SecondaryActivityNavigator.kt")
        val activity = read("src/main/java/io/github/kwensiu/dpis/settings/NotificationSettingsActivity.kt")
        val notificationContent = read("src/main/java/io/github/kwensiu/dpis/settings/ui/NotificationSettingsContent.kt")
        val diagnosticService = read("src/main/java/io/github/kwensiu/dpis/diagnostics/device/DiagnosticForegroundService.kt")
        val switchRow = read("src/main/java/io/github/kwensiu/dpis/settings/ui/SettingsWorkspaceContent.kt")
        val actions = read("src/main/java/io/github/kwensiu/dpis/process/ui/RestartActionDialogs.kt")
        val reloadHook = actions.substringAfter("fun reloadHook()").substringBefore("fun stopScope(")
        val stopScope = actions.substringAfter("fun stopScope(").substringBefore("fun restartSystemUi(")
        val presentation = read("src/main/java/io/github/kwensiu/dpis/ui/MainWorkspacePresentationCoordinator.kt")
        val wearPresentation = presentation.substringAfter("fun renderWear(").substringBefore("fun refreshApps()")

        assertTrue(reloadHook.contains("notifications.postHookReloadBusy"))
        assertTrue(Regex("""SettingsSwitchRow\(\s*null,""").findAll(notificationContent).count() == 4)
        assertTrue(notificationContent.indexOf("R.string.settings_notifications_enabled") < notificationContent.indexOf("PageChromeTokens.SectionBlockGap"))
        assertTrue(notificationContent.indexOf("PageChromeTokens.SectionBlockGap") < notificationContent.indexOf("R.string.settings_scope_stop_notifications"))
        assertTrue(notificationContent.contains("R.string.settings_diagnostic_foreground_notification"))
        assertTrue(notificationContent.contains("R.string.settings_diagnostic_foreground_notification_hint"))
        val foregroundStart = diagnosticService.substringAfter("fun start(").substringBefore("fun stop(")
        foregroundStart.assertContainsAll("configStore.diagnosticForegroundNotificationEnabled")
        assertFalse(foregroundStart.contains("configStore.notificationsEnabled"))
        diagnosticService.assertContainsAll("if (!configStore.notificationsEnabled)")
        assertFalse(diagnosticService.contains("diagnosticResultNotificationsEnabled"))
        assertFalse(notificationContent.contains("R.string.settings_notifications_enabled_hint"))
        switchRow.assertContainsAll("iconRes: Int?", "leadingContent = iconRes?.let")
        assertFalse(reloadHook.contains("notifications.postScopeStopBusy"))
        assertTrue(stopScope.contains("notifications.postScopeStopBusy"))
        assertFalse(stopScope.contains("notifications.postHookReloadBusy"))
        settings.assertContainsAll(
            "R.drawable.ic_notifications_24",
            "R.string.settings_notifications_title",
            "onOpenNotifications",
        )
        wearSettings.assertContainsAll(
            "R.drawable.ic_notifications_24",
            "R.string.settings_notifications_title",
            "onOpenNotifications",
        )
        assertTrue(wearPresentation.contains("WearSettingsWorkspaceContent("))
        assertTrue(wearPresentation.contains("settings::openNotifications"))
        session.assertContainsAll("override fun openNotifications()", "SecondaryDestination.Notifications")
        navigator.assertContainsAll("SecondaryDestination.Notifications", "NotificationSettingsActivity::class.java")
        activity.assertContainsAll("NotificationSettingsActivityContent(", "config::setNotificationsEnabled")
        read("src/main/AndroidManifest.xml").assertContainsAll(".settings.NotificationSettingsActivity")
    }

    @Test
    fun settingsControllerOwnsSemanticRowsAndDebugGates() {
        val source = read("src/main/java/io/github/kwensiu/dpis/settings/ui/SystemServerSettingsPageController.kt")
        val session = read("src/main/java/io/github/kwensiu/dpis/settings/ui/SettingsWorkspaceSession.kt")
        val content = read("src/main/java/io/github/kwensiu/dpis/settings/ui/SettingsWorkspaceContent.kt")
        session.assertContainsAll(
            "SecondaryDestination.Experimental",
            "SecondaryDestination.Donate",
        )
        source.assertContainsAll(
            "if (!BuildConfig.DEBUG) {",
            "private fun onHooksEnabledChanged(",
            "if (!store!!.setSystemServerSafeModeEnabled(enabled))",
            ": DpisApplication.ServiceStateListener",
            "DpisApplication.addServiceStateListener(this, true)",
            "DpisApplication.removeServiceStateListener(this)",
            "override fun onServiceStateChanged()",
            "store = DpisApplication.getConfigStore()",
            "val hidden = resolveLauncherIconHiddenState(",
            "LauncherIconVisibilityStore(activity)",
            "launcherIconVisibilityStore.isHidden =",
            "ComponentName(",
            "MainActivity::class.java.name + \"Launcher\"",
            "settingsRuntimeCoordinator.onSafeModePersisted()",
            "settingsRuntimeCoordinator.onGlobalLogPersisted(",
            "settingsRuntimeCoordinator.onFontDebugOverlayPersisted(",
            "PageSettingsStore.setHomeActivationDetectionEnabled(activity, enabled)",
            "handle.update(",
        )
        source.assertNotContainsAll("RuntimeConfigDelivery", "RuntimeDebugPropertySyncer")
        content.assertContainsAll(
            "R.drawable.ic_experiment_24",
            "R.drawable.ic_volunteer_24",
            "R.drawable.ic_save_24",
            "R.drawable.ic_upload_file_24",
            "R.drawable.ic_language_24",
            "R.drawable.ic_hide_image_24",
            "R.string.settings_home_activation_detection_label",
            "if (systemHooksVisible)",
            "if (debugSettingsVisible)",
            "DpisSwitch(",
        )
        read("src/main/java/io/github/kwensiu/dpis/settings/ui/SettingsWorkspaceConfirmDialogs.kt").apply {
            assertContainsAll("R.string.settings_hide_launcher_icon_confirm_title", "R.string.settings_hide_launcher_icon_confirm_message")
            assertNotContainsAll("system_safe_mode_disable_confirm")
        }
        source.assertNotContainsAll("if (!setLauncherAliasHidden(requestedHidden))", "getPackageName() + \".MainActivityLauncher\"", "R.layout.dialog_process_action_confirm", "new AlertDialog.Builder(this)")
        read("src/main/java/io/github/kwensiu/dpis/config/GlobalConfigStore.kt").assertContainsAll("!BuildConfig.DEBUG", "SYSTEM_SERVER_HOOKS_ENABLED, true")
        read("src/main/res/values/strings.xml").apply {
            assertContainsAll("settings_home_activation_detection_label", "settings_home_activation_detection_hint")
            assertNotContainsAll("system_safe_mode_disable_confirm")
        }
    }

    @Test
    fun backupDialogsAndImportFlowUseSharedComposeHost() {
        val source = read("src/main/java/io/github/kwensiu/dpis/settings/ui/SystemServerSettingsPageController.kt")
        val backupHost = read("src/main/java/io/github/kwensiu/dpis/backup/ui/ConfigBackupHost.kt")
        val dialogs = read("src/main/java/io/github/kwensiu/dpis/settings/ui/SettingsComposeDialogs.kt")
        val dialogLayout = read("src/main/java/io/github/kwensiu/dpis/ui/dialog/DialogLayout.kt")
        source.assertContainsAll(
            "ConfigBackupFactory.createHost(",
            "showBackupActions(",
            "SettingsComposeDialogs.showLanguage(",
            "backupHost.launchImportPicker()",
            "backupHost.confirmPendingImport()",
            "RestoreScopePromptStore(activity).replacePendingScope(moduleScope)",
        )
        assertFalse(source.contains("relaunchDpisTask()"))
        assertFalse(source.contains("Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK"))
        backupHost.assertContainsAll(
            "fun launchImportPicker()",
            "fun confirmPendingImport()",
            "coordinator(store).export(uri)",
        )
        read("src/main/java/io/github/kwensiu/dpis/settings/ui/SettingsWorkspaceConfirmDialogs.kt").assertContainsAll(
            "R.string.settings_hide_launcher_icon_confirm_title",
        )
        read("src/main/java/io/github/kwensiu/dpis/settings/ui/SettingsWorkspaceContent.kt").assertContainsAll(
            "SettingsWorkspaceConfirmDialogs(",
        )
        read("src/main/java/io/github/kwensiu/dpis/ui/wear/WearWorkspaceContent.kt").assertContainsAll(
            "SettingsWorkspaceConfirmDialogs(",
        )
        source.assertNotContainsAll("android.os.Process.killProcess(android.os.Process.myPid())", "RootCommandRunner.run(\"reboot\")")
        dialogs.assertContainsAll("BackupActionsDialogContent(", "R.string.config_backup_export_action", "R.string.config_backup_import_action", "BackupActionTile(", "modifier.heightIn(min = 144.dp, max = 220.dp)", "ComposeOverlay.show(activity)", "ModalDialog(onDismissRequest = dismiss)")
        dialogLayout.assertContainsAll("DialogChrome.SurfacePadding", ".weight(1f, fill = false)", "LocalSpacing.current")
        read("src/main/java/io/github/kwensiu/dpis/DpisApplication.kt").assertContainsAll(
            "fun reloadConfigStore()",
            "if (application.hasCompletedOnboarding())",
            "application.initializeRootRuntime(localStore)",
            "RootAccessProbe.cachedResult().status != RootAccessProbe.Status.AVAILABLE",
            "notifyServiceStateChanged()",
        )
    }

    @Test
    fun rowLayoutsAndFontDebugSurfaceKeepExpectedSpacing() {
        read("src/main/java/io/github/kwensiu/dpis/fonts/ui/FontDebugComposeSheet.kt").assertContainsAll("DialogChrome.HorizontalPadding", "MaterialTheme.colorScheme.surfaceContainer", "MaterialTheme.colorScheme.errorContainer")
    }

    @Test
    fun xmlThemeCatalogIsWindowChromeOnly() {
        val styles = read("src/main/res/values/styles.xml")
        styles.assertContainsAll(
            "name=\"Theme.Dpis\"",
            "name=\"Theme.Dpis.QuickConfig\"",
            "name=\"Theme.Dpis.Ingest\"",
        )
        styles.assertNotContainsAll("Widget.Dpis", "dpis_stop_container", "dpis_warn_container")
        read("src/main/res/values/strings.xml").assertContainsAll("<string name=\"scope_remove_button\">Remove</string>")
    }

    private fun read(relativePath: String) = SourceSmokeTestPaths.read(relativePath)
    private fun String.assertContainsAll(vararg needles: String) = needles.forEach { assertTrue("Missing $it", contains(it)) }
    private fun String.assertNotContainsAll(vararg needles: String) = needles.forEach { assertTrue("Unexpected $it", !contains(it)) }
    private fun assertInOrder(source: String, vararg needles: String) {
        for (index in 0 until needles.lastIndex) {
            assertTrue(
                "${needles[index]} must precede ${needles[index + 1]}",
                source.indexOf(needles[index]) < source.indexOf(needles[index + 1]),
            )
        }
    }
}
