package io.github.kwensiu.dpis.settings.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth

import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import io.github.kwensiu.dpis.BuildConfig
import io.github.kwensiu.dpis.R
import io.github.kwensiu.dpis.about.TranslationContributorCatalog
import io.github.kwensiu.dpis.settings.AppLocaleManager
import io.github.kwensiu.dpis.settings.SettingsUiState
import io.github.kwensiu.dpis.settings.ThemeModeStore
import io.github.kwensiu.dpis.ui.design.ChoiceMenu
import io.github.kwensiu.dpis.ui.design.ChoiceOption
import io.github.kwensiu.dpis.ui.design.LocalSpacing
import io.github.kwensiu.dpis.ui.design.ThemeSwatchPreviewCache
import io.github.kwensiu.dpis.ui.design.rememberClickAction
import io.github.kwensiu.dpis.ui.design.rememberClickValueAction
import io.github.kwensiu.dpis.ui.editor.DpisSwitch
import io.github.kwensiu.dpis.ui.workspace.AnimatedConditionalItem
import io.github.kwensiu.dpis.ui.workspace.PageBarBehavior
import io.github.kwensiu.dpis.ui.workspace.PageScaffold
import io.github.kwensiu.dpis.ui.workspace.PageScrollPositionStore

import io.github.kwensiu.dpis.ui.workspace.PageSectionLabel
import io.github.kwensiu.dpis.ui.workspace.dpisSegmentedShapes
import io.github.kwensiu.dpis.ui.workspace.rememberRestorableScrollState
import io.github.kwensiu.dpis.ui.workspace.segmentedRowColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/** Compose rendering only; all settings workflows execute through Java-owned actions. */
@Composable
fun SettingsWorkspaceContent(
    state: SettingsUiState?,
    padding: PaddingValues,
    onHooksChanged: (Boolean) -> Unit,
    onSafeModeChanged: (Boolean) -> Unit,
    onGlobalLogChanged: (Boolean) -> Unit,
    onHomeActivationDetectionChanged: (Boolean) -> Unit,
    onOpenNotifications: () -> Unit,
    onOpenLogs: () -> Unit,
    onLauncherHiddenChanged: (Boolean) -> Unit,
    onFontDebug: () -> Unit,
    onFontLibrary: () -> Unit,
    onExperimental: () -> Unit,
    onThemeSettings: () -> Unit,
    onLanguageSelected: (String) -> Boolean,
    onBackup: () -> Unit,
    onCacheManagement: () -> Unit,
    onRestartOnboarding: () -> Unit,
    onAbout: () -> Unit,
    onDonate: () -> Unit,
    scrollStore: PageScrollPositionStore,
) {
    var showLanguageMenu by rememberSaveable { mutableStateOf(false) }
    var hideLauncherVisible by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    val systemContext = context.applicationContext
    LaunchedEffect(systemContext) {
        withContext(Dispatchers.Default) {
            if (!ThemeModeStore.isDynamicColorEnabled(systemContext)) {
                ThemeSwatchPreviewCache.prefetch(
                    ThemeModeStore.getPaletteStyle(systemContext),
                    ThemeModeStore.getColorSpecification(systemContext),
                )
            }
        }
    }
    val languageOptions = AppLocaleManager.supportedLanguages().map {
        val label = if (it.tag == AppLocaleManager.TAG_FOLLOW_SYSTEM) {
            // The activity context is wrapped in the selected app language; the
            // application context keeps the device language for this option.
            systemContext.getString(it.labelResId)
        } else {
            stringResource(it.labelResId)
        }
        ChoiceOption(it.tag, label)
    }
    val selectedLanguageTag = AppLocaleManager.getLanguageTag(context)
    val selectedLanguageLabel = languageOptions.firstOrNull { it.value == selectedLanguageTag }?.label
        ?: stringResource(R.string.settings_language_follow_system)
    val translationContributors = TranslationContributorCatalog.forLanguage(
        AppLocaleManager.getLanguageTag(context)
    )
    val debugSettingsVisible = BuildConfig.DEBUG
    val systemHooksVisible = debugSettingsVisible
    val generalItemCount = 5 + (if (systemHooksVisible) 1 else 0) +
        (if (debugSettingsVisible) 1 else 0) +
        (if (state?.globalLogEnabled == true) 1 else 0)
    val systemHooksOffset = 1 + (if (systemHooksVisible) 1 else 0)
    val safeModeOffset = if (debugSettingsVisible) 1 else 0
    val scrollState = rememberRestorableScrollState("settings", scrollStore)
    val languageAnchor = rememberLanguageRowAnchor(scrollState)
    PageScaffold(
        pageBar = PageBarBehavior.Collapsing,
        onBack = null,
        titleRes = R.string.system_settings_title,
        scrollStore = scrollStore,
        scrollKey = "settings",
        bodyInsets = padding,
        scrollState = scrollState,
        extraBottomPadding = LocalSpacing.current.xl,
        columnContent = {
            SettingsGroup(R.string.system_settings_section_general) {
                SettingsEntry(
                    R.drawable.ic_notifications_24,
                    R.string.settings_notifications_title,
                    R.string.settings_notifications_hint,
                    enabled = true,
                    index = 0,
                    total = generalItemCount,
                    onOpenNotifications,
                )
                if (systemHooksVisible) {
                    SettingsSwitchRow(
                        R.drawable.ic_android_24,
                        R.string.system_hooks_enabled_label,
                        R.string.system_hooks_enabled_hint,
                        state?.systemHooksEnabled == true,
                        state?.storeAvailable == true,
                        index = 1,
                        total = generalItemCount,
                        onHooksChanged,
                    )
                }
                if (debugSettingsVisible) {
                    SettingsSwitchRow(
                        R.drawable.ic_shield_24,
                        R.string.system_safe_mode_label,
                        R.string.system_safe_mode_hint,
                        state?.safeModeEnabled == true,
                        state?.storeAvailable == true,
                        index = systemHooksOffset,
                        total = generalItemCount,
                        onSafeModeChanged,
                    )
                }
                SettingsSwitchRow(
                    R.drawable.ic_check_circle_24,
                    R.string.settings_home_activation_detection_label,
                    R.string.settings_home_activation_detection_hint,
                    state?.homeActivationDetectionEnabled == true,
                    state?.storeAvailable == true,
                    index = systemHooksOffset + safeModeOffset,
                    total = generalItemCount,
                    onHomeActivationDetectionChanged,
                )
                SettingsSwitchRow(
                    R.drawable.ic_view_kanban_24,
                    R.string.global_log_enabled_label,
                    R.string.global_log_enabled_hint,
                    state?.globalLogEnabled == true,
                    state?.storeAvailable == true,
                    index = systemHooksOffset + safeModeOffset + 1,
                    total = generalItemCount,
                    onGlobalLogChanged,
                )
                AnimatedConditionalItem(visible = state?.globalLogEnabled == true) {
                    SettingsEntry(
                        R.drawable.ic_overview_24,
                        R.string.tools_log_title,
                        R.string.tools_log_subtitle,
                        state?.storeAvailable == true,
                        index = systemHooksOffset + safeModeOffset + 2,
                        total = generalItemCount,
                        onOpenLogs,
                    )
                }
                SettingsEntry(
                    R.drawable.ic_upload_file_24,
                    R.string.settings_font_library_label,
                    R.string.settings_font_library_hint,
                    state?.storeAvailable == true,
                    index = systemHooksOffset + safeModeOffset + 2 +
                        (if (state?.globalLogEnabled == true) 1 else 0),
                    total = generalItemCount,
                    onFontLibrary,
                )
                SettingsEntry(
                    R.drawable.ic_experiment_24,
                    R.string.settings_experimental_title,
                    R.string.settings_experimental_hint,
                    state?.storeAvailable == true,
                    index = systemHooksOffset + safeModeOffset + 3 +
                        (if (state?.globalLogEnabled == true) 1 else 0),
                    total = generalItemCount,
                    onExperimental,
                )
            }
            SettingsGroup(R.string.settings_section_theme) {
                val themeItemCount = 3 + translationContributors.size
                SettingsEntry(
                    R.drawable.ic_format_paint_24,
                    R.string.settings_theme_settings_title,
                    R.string.settings_theme_settings_hint,
                    enabled = true,
                    index = 0,
                    total = themeItemCount,
                    onThemeSettings,
                )
                SettingsSwitchRow(
                    R.drawable.ic_hide_image_24,
                    R.string.settings_hide_launcher_icon_label,
                    null,
                    state?.launcherIconHidden == true,
                    state?.storeAvailable == true,
                    index = 1,
                    total = themeItemCount,
                    { hidden ->
                        if (hidden) hideLauncherVisible = true else onLauncherHiddenChanged(false)
                    },
                )
                ChoiceMenu(
                    expanded = showLanguageMenu,
                    options = languageOptions,
                    selected = selectedLanguageTag,
                    onDismiss = { showLanguageMenu = false },
                    onSelected = { selectedTag ->
                        showLanguageMenu = false
                        if (onLanguageSelected(selectedTag)) {
                            languageAnchor.saveForRecreation(scrollState.viewportSize)
                        }
                    },
                ) {
                    SettingsChoiceRow(
                        iconRes = R.drawable.ic_language_24,
                        title = R.string.settings_language_label,
                        modifier = Modifier.onGloballyPositioned { coordinates ->
                            languageAnchor.top = coordinates.positionInRoot().y.roundToInt()
                        },
                        value = selectedLanguageLabel,
                        enabled = state?.storeAvailable == true,
                        index = 2,
                        total = themeItemCount,
                        onClick = { showLanguageMenu = true },
                    )
                }
                translationContributors.forEachIndexed { index, contributor ->
                    SettingsEntry(
                        contributor.iconRes,
                        contributor.labelRes,
                        contributor.nameRes,
                        enabled = true,
                        index = index + 3,
                        total = themeItemCount,
                        onClick = {},
                        showTrailingIcon = false,
                    )
                }
            }
            SettingsGroup(R.string.settings_section_other) {
                SettingsEntry(
                    R.drawable.ic_save_24,
                    R.string.settings_config_backup_label,
                    R.string.settings_config_backup_hint,
                    state?.storeAvailable == true,
                    index = 0,
                    total = 3,
                    onBackup,
                )
                SettingsEntry(
                    R.drawable.ic_mop_24,
                    R.string.cache_management_title,
                    R.string.feedback_diagnostic_cache_retention_hint,
                    enabled = state?.storeAvailable == true,
                    index = 1, total = 3,
                    onCacheManagement
                )
                SettingsEntry(
                    R.drawable.ic_refresh_24,
                    R.string.settings_restart_onboarding_label,
                    R.string.settings_restart_onboarding_hint,
                    state?.storeAvailable == true,
                    index = 2,
                    total = 3,
                    onRestartOnboarding,
                )
            }
            SettingsGroup(R.string.settings_section_about) {
                SettingsEntry(
                    R.drawable.ic_info_24,
                    R.string.settings_about_label,
                    R.string.settings_about_hint,
                    enabled = true,
                    index = 0,
                    total = 2,
                    onAbout,
                )
                SettingsEntry(
                    R.drawable.ic_volunteer_24,
                    R.string.settings_donate_label,
                    R.string.settings_donate_hint,
                    enabled = true,
                    index = 1,
                    total = 2,
                    onDonate,
                )
            }
        },
    )
    SettingsWorkspaceConfirmDialogs(
        hideLauncherVisible = hideLauncherVisible,
        onDismissHideLauncher = { hideLauncherVisible = false },
        onConfirmHideLauncher = {
            hideLauncherVisible = false
            onLauncherHiddenChanged(true)
        },
    )
}

@Composable
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
internal fun SettingsGroup(title: Int, content: @Composable ColumnScope.() -> Unit) {
    androidx.compose.foundation.layout.Column {
        PageSectionLabel(stringResource(title))
        androidx.compose.foundation.layout.Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
            content = content
        )
    }
}

@Composable
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
internal fun SettingsSwitchRow(
    @androidx.annotation.DrawableRes iconRes: Int?,
    title: Int,
    @androidx.annotation.StringRes summary: Int?,
    checked: Boolean,
    enabled: Boolean,
    index: Int,
    total: Int,
    onChanged: (Boolean) -> Unit
) {
    val hapticChanged = rememberClickValueAction(onChanged)
    SegmentedListItem(
        onClick = { hapticChanged(!checked) },
        enabled = enabled,
        shapes = dpisSegmentedShapes(index, total),
        colors = segmentedRowColors(),
        verticalAlignment = Alignment.CenterVertically,
        leadingContent = iconRes?.let { iconResource ->
            { Icon(painterResource(iconResource), contentDescription = null) }
        },
        content = { Text(stringResource(title)) },
        supportingContent = summary?.let { summaryRes ->
            { Text(stringResource(summaryRes)) }
        },
        trailingContent = {
            DpisSwitch(
                checked = checked,
                onCheckedChange = hapticChanged,
                enabled = enabled
            )
        }
    )
}

@Composable
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
internal fun SettingsChoiceRow(
    @androidx.annotation.DrawableRes iconRes: Int,
    title: Int,
    value: String,
    enabled: Boolean,
    index: Int,
    total: Int,
    modifier: Modifier = Modifier,
    @androidx.annotation.StringRes supportingText: Int? = null,
    onClick: () -> Unit,
) {
    val hapticClick = rememberClickAction(onClick)
    SegmentedListItem(
        modifier = modifier,
        onClick = hapticClick,
        enabled = enabled,
        shapes = dpisSegmentedShapes(index, total),
        colors = segmentedRowColors(),
        verticalAlignment = Alignment.CenterVertically,
        leadingContent = { Icon(painterResource(iconRes), contentDescription = null) },
        content = { Text(stringResource(title)) },
        supportingContent = supportingText?.let { textRes ->
            { Text(stringResource(textRes)) }
        },
        trailingContent = {
            Text(
                value,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
        },
    )
}

@Composable
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
private fun SettingsEntry(
    @androidx.annotation.DrawableRes iconRes: Int,
    title: Int,
    summary: String,
    enabled: Boolean,
    index: Int,
    total: Int,
    onClick: () -> Unit,
    showTrailingIcon: Boolean = true,
) {
    val hapticClick = rememberClickAction(onClick)
    SegmentedListItem(
        onClick = hapticClick,
        enabled = enabled,
        shapes = dpisSegmentedShapes(index, total),
        colors = segmentedRowColors(),
        verticalAlignment = Alignment.CenterVertically,
        leadingContent = { Icon(painterResource(iconRes), contentDescription = null) },
        content = { Text(stringResource(title)) },
        supportingContent = { Text(summary) },
        trailingContent = if (showTrailingIcon) {
            {
                Icon(
                    painterResource(R.drawable.ic_chevron_right_24),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else null
    )
}

@Composable
private fun SettingsEntry(
    @androidx.annotation.DrawableRes iconRes: Int,
    title: Int,
    summary: Int,
    enabled: Boolean,
    index: Int,
    total: Int,
    onClick: () -> Unit,
    showTrailingIcon: Boolean = true,
) = SettingsEntry(
    iconRes,
    title,
    stringResource(summary),
    enabled,
    index,
    total,
    onClick,
    showTrailingIcon,
)
