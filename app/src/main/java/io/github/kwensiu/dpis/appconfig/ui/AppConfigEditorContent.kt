package io.github.kwensiu.dpis.appconfig.ui

import android.widget.ImageView
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.keyframes
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.graphicsLayer
import android.animation.ValueAnimator
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.material3.Surface
import io.github.kwensiu.dpis.R
import io.github.kwensiu.dpis.appconfig.editor.AppConfigEditorChip
import io.github.kwensiu.dpis.appconfig.editor.EditorPresentation
import io.github.kwensiu.dpis.ui.appicon.rememberInstalledAppIcon
import io.github.kwensiu.dpis.fonts.runtime.FontApplyMode
import io.github.kwensiu.dpis.root.SystemUiRestart
import io.github.kwensiu.dpis.ui.ConfigEditorDestination
import io.github.kwensiu.dpis.ui.editor.AppIdentityMarqueeText
import io.github.kwensiu.dpis.ui.editor.EditorUiTokens
import io.github.kwensiu.dpis.ui.editor.CompactEditorTextField
import io.github.kwensiu.dpis.ui.editor.EditorClearButton
import io.github.kwensiu.dpis.ui.editor.EditorTypefaceHookRow
import io.github.kwensiu.dpis.ui.editor.EditorValueModeRow
import io.github.kwensiu.dpis.ui.editor.FeedbackButton
import io.github.kwensiu.dpis.ui.editor.dangerButtonColors
import io.github.kwensiu.dpis.ui.editor.successButtonColors
import io.github.kwensiu.dpis.ui.editor.warningButtonColors
import io.github.kwensiu.dpis.ui.editor.FeedbackOutlinedButton
import io.github.kwensiu.dpis.ui.design.LocalSpacing
import io.github.kwensiu.dpis.ui.editor.LocalTextInputFocusBoundary
import io.github.kwensiu.dpis.ui.design.dpisClickable
import io.github.kwensiu.dpis.ui.workspace.edgeToEdgeContentBottomPadding
import io.github.kwensiu.dpis.ui.editor.rememberEditorControlHeight
import io.github.kwensiu.dpis.ui.editor.rememberTextInputFocusBoundary
import io.github.kwensiu.dpis.ui.editor.reportTextInputFocusBounds
import io.github.kwensiu.dpis.viewport.ViewportTargetType

@Composable
fun AppConfigEditorContent(
    state: EditorPresentation.State,
    showInlineHeaderControls: Boolean,
    contentPadding: PaddingValues = EditorUiTokens.ContentPadding,
    onAdvancedAnchorMeasured: ((androidx.compose.ui.unit.Dp) -> Unit)? = null,
    extraTopPadding: androidx.compose.ui.unit.Dp = 0.dp,
) {
    val draft = state.draft
    val appIcon = rememberInstalledAppIcon(state.item.packageName, state.item.icon)
    val focusManager = LocalFocusManager.current
    val inputFocusBoundary = LocalTextInputFocusBoundary.current ?: rememberTextInputFocusBoundary()
    val density = LocalDensity.current
    val completeInput = { focusManager.clearFocus(force = true) }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(contentPadding)
            .padding(top = extraTopPadding)
            .padding(bottom = edgeToEdgeContentBottomPadding(0.dp))
    ) {
        Column {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(EditorUiTokens.AppIconSize)
                        .clip(EditorUiTokens.AppIconShape)
                        // The rounded surface is only needed while the real app icon is absent.
                        .then(
                            if (appIcon == null) {
                                Modifier.background(
                                    MaterialTheme.colorScheme.surfaceContainerHighest
                                )
                            } else {
                                Modifier
                            }
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    appIcon?.let { icon ->
                        AndroidView(
                            factory = { ImageView(it).apply { scaleType = ImageView.ScaleType.FIT_CENTER } },
                            update = { it.setImageDrawable(icon) },
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
                Column(
                    modifier = Modifier.weight(1f)
                        .padding(start = EditorUiTokens.AppIconGap),
                    verticalArrangement = Arrangement.Center
                ) {
                    AppIdentityMarqueeText(state.item.label,
                        modifier = Modifier.fillMaxWidth(),
                        // Trim only the boundary facing the package name. The normal title line
                        // height remains intact, so this does not make the glyphs feel cramped.
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontWeight = FontWeight.Bold,
                            platformStyle = PlatformTextStyle(includeFontPadding = false),
                            lineHeightStyle = LineHeightStyle(
                                alignment = LineHeightStyle.Alignment.Center,
                                trim = LineHeightStyle.Trim.LastLineBottom,
                                mode = LineHeightStyle.Mode.Fixed
                            )
                        ))
                    AppIdentityMarqueeText(state.item.packageName, modifier = Modifier.fillMaxWidth(), style = MaterialTheme.typography.bodyMedium.copy(
                        platformStyle = PlatformTextStyle(includeFontPadding = false),
                        lineHeightStyle = LineHeightStyle(
                            alignment = LineHeightStyle.Alignment.Center,
                            trim = LineHeightStyle.Trim.FirstLineTop,
                            mode = LineHeightStyle.Mode.Fixed
                        )
                    ),
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            state.versionName.ifBlank { "-" },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (showInlineHeaderControls) {
                            AppConfigEditorSessionChip(
                                chip = state.chip,
                                compact = true,
                                modifier = Modifier.padding(start = 8.dp),
                                unsavedFeedbackRequest = state.unsavedFeedbackRequest,
                            )
                        }
                    }
                }
                if (showInlineHeaderControls) {
                    AppConfigDiagnosticButton(state, Modifier.padding(start = 8.dp))
                }
            }
        }
        Spacer(Modifier.height(EditorUiTokens.HeaderToFirstInputGap))
        EditorValueModeRow(
            input = { modifier, onFocusChanged ->
                CompactEditorTextField(
                    value = draft.viewportInputFor(draft.viewportMode),
                    onValueChange = state.actions::updateViewportInput,
                    modifier = modifier
                        .reportTextInputFocusBounds(inputFocusBoundary, "viewport"),
                    isError = !state.viewportInputValid,
                    label = stringResource(
                        if (state.usesAbsoluteViewport()) {
                            R.string.dialog_viewport_hint_absolute
                        } else {
                            R.string.dialog_viewport_hint_scale
                        }
                    ),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    onFocusChanged = onFocusChanged,
                    trailingIcon = if (draft.viewportInputFor(draft.viewportMode).isNotEmpty()) {
                        { EditorClearButton { state.actions.updateViewportInput("") } }
                    } else null
                )
            },
            first = stringResource(R.string.dialog_viewport_mode_system),
            second = stringResource(R.string.dialog_viewport_mode_compat),
            firstSelected = !state.usesAbsoluteViewport(),
            onFirst = {
                completeInput()
                state.actions.changeViewportMode(ViewportTargetType.RELATIVE_SCALE)
            },
            onSecond = {
                completeInput()
                state.actions.changeViewportMode(ViewportTargetType.ABSOLUTE_DP)
            },
            labelStyle = MaterialTheme.typography.labelSmall,
        )
        Spacer(Modifier.height(EditorUiTokens.InputRowLayoutGap))
        EditorValueModeRow(
            input = { modifier, onFocusChanged ->
                CompactEditorTextField(
                    value = draft.fontInput,
                    onValueChange = state.actions::updateFontInput,
                    modifier = modifier
                        .reportTextInputFocusBounds(inputFocusBoundary, "font"),
                    isError = !state.fontInputValid,
                    label = stringResource(R.string.dialog_font_scale_hint),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    onFocusChanged = onFocusChanged,
                    trailingIcon = if (draft.fontInput.isNotEmpty()) {
                        { EditorClearButton { state.actions.updateFontInput("") } }
                    } else null
                )
            },
            first = stringResource(R.string.dialog_font_mode_system),
            second = stringResource(R.string.dialog_font_mode_compat),
            firstSelected = state.usesSystemFontMode(),
            onFirst = {
                completeInput()
                state.actions.changeFontMode(FontApplyMode.SYSTEM_EMULATION)
            },
            onSecond = {
                completeInput()
                state.actions.changeFontMode(FontApplyMode.FIELD_REWRITE)
            },
            labelStyle = MaterialTheme.typography.labelSmall,
        )
        if (state.showsWechatDpi()) {
            DisposableEffect(inputFocusBoundary) {
                onDispose { inputFocusBoundary.removeInput("wechat") }
            }
            Spacer(Modifier.height(EditorUiTokens.InputRowLayoutGap))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(EditorUiTokens.FieldTopInset + rememberEditorControlHeight()),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                // Keep the app-specific field on the same bottom edge as the standard
                // value/mode rows. The shared row height reserves the floating-label inset,
                // so the visible gaps above and below this row remain consistent.
                verticalAlignment = Alignment.Bottom
            ) {
                CompactEditorTextField(
                    value = draft.wechatDpiInput,
                    onValueChange = state.actions::updateWechatDpiInput,
                    modifier = Modifier
                        .weight(1f)
                        .reportTextInputFocusBounds(inputFocusBoundary, "wechat"),
                    isError = !state.wechatDpiInputValid,
                    label = stringResource(R.string.dialog_wechat_dpi_hint),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    trailingIcon = if (draft.wechatDpiInput.isNotEmpty()) {
                        { EditorClearButton { state.actions.updateWechatDpiInput("") } }
                    } else null
                )
                Box(
                    modifier = Modifier
                        .size(rememberEditorControlHeight())
                        .clip(EditorUiTokens.ActionShape)
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant,
                            EditorUiTokens.ActionShape)
                        .dpisClickable(role = Role.Button, onClick = {
                            completeInput()
                            state.actions.showWechatDpiHelp()
                        }),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_question_mark_24),
                        contentDescription = stringResource(R.string.dialog_wechat_dpi_help_button),
                        modifier = Modifier.size(24.dp),
                        tint = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                }
            }
        }
        Spacer(Modifier.height(EditorUiTokens.ControlGroupGap))
        EditorTypefaceHookRow(
            primary = { modifier ->
                FeedbackOutlinedButton(
                    onClick = {
                        completeInput()
                        state.actions.navigate(ConfigEditorDestination.TYPEFACE)
                    },
                    modifier = modifier.height(rememberEditorControlHeight()),
                    shape = EditorUiTokens.FieldAndActionShape,
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = MaterialTheme.colorScheme.primary
                    ),
                    contentPadding = PaddingValues(horizontal = LocalSpacing.current.none, vertical = LocalSpacing.current.none)
                ) {
                    AppIdentityMarqueeText(
                        text = state.typefaceSelectorText,
                        modifier = Modifier.fillMaxWidth(),
                        style = MaterialTheme.typography.labelLarge,
                        centerWhenStatic = true,
                        textHorizontalInset = LocalSpacing.current.lg,
                        owningSurfaceColor = MaterialTheme.colorScheme.surfaceContainer,
                    )
                }
            },
            secondary = { modifier ->
                FeedbackOutlinedButton(
                    onClick = {
                        completeInput()
                        state.actions.navigate(ConfigEditorDestination.HOOK_CHAIN_INTERFACE)
                    },
                    modifier = modifier.height(rememberEditorControlHeight()),
                    shape = EditorUiTokens.FieldAndActionShape,
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = MaterialTheme.colorScheme.primary
                    ),
                    contentPadding = PaddingValues(horizontal = LocalSpacing.current.none, vertical = LocalSpacing.current.none)
                ) {
                    AppIdentityMarqueeText(
                        text = state.hookChainText,
                        modifier = Modifier.fillMaxWidth(),
                        style = MaterialTheme.typography.labelLarge,
                        centerWhenStatic = true,
                        textHorizontalInset = LocalSpacing.current.md,
                        owningSurfaceColor = MaterialTheme.colorScheme.surfaceContainer,
                    )
                }
            }
        )
        Spacer(Modifier.height(EditorUiTokens.ControlGroupGap))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(EditorUiTokens.ProcessActionGap)
        ) {
            if (state.item.packageName == SystemUiRestart.PACKAGE_NAME) {
                FeedbackButton(
                    onClick = {
                        completeInput()
                        state.actions.restartProcess()
                    },
                    modifier = Modifier.fillMaxWidth().height(rememberEditorControlHeight()),
                    shape = EditorUiTokens.ActionShape,
                    colors = warningButtonColors(),
                ) {
                    Text(stringResource(R.string.restart_system_ui_title), style = MaterialTheme.typography.labelLarge)
                }
                return@Row
            }
            FeedbackButton(
                onClick = {
                    completeInput()
                    state.actions.stopProcess()
                },
                modifier = Modifier.weight(1f).height(rememberEditorControlHeight()),
                shape = EditorUiTokens.ActionShape,
                colors = dangerButtonColors(),
                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp)
            ) {
                Text(stringResource(R.string.dialog_stop_button), style = MaterialTheme.typography.labelLarge,
                    textAlign = TextAlign.Center, maxLines = 1)
            }
            FeedbackButton(
                onClick = {
                    completeInput()
                    state.actions.restartProcess()
                },
                modifier = Modifier.weight(1f).height(rememberEditorControlHeight()),
                shape = EditorUiTokens.ActionShape,
                colors = warningButtonColors(),
                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp)
            ) {
                Text(stringResource(R.string.dialog_restart_button), style = MaterialTheme.typography.labelLarge,
                    textAlign = TextAlign.Center, maxLines = 1)
            }
            FeedbackButton(
                onClick = {
                    completeInput()
                    state.actions.startProcess()
                },
                modifier = Modifier.weight(1f).height(rememberEditorControlHeight()),
                shape = EditorUiTokens.ActionShape,
                colors = successButtonColors(),
                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp)
            ) {
                Text(stringResource(R.string.dialog_start_button), style = MaterialTheme.typography.labelLarge,
                    textAlign = TextAlign.Center, maxLines = 1)
            }
        }
        Spacer(Modifier.height(EditorUiTokens.ControlGroupGap))
        FeedbackButton(
            onClick = {
                completeInput()
                state.actions.save()
            },
            modifier = Modifier.fillMaxWidth().height(rememberEditorControlHeight()),
            enabled = state.saveEnabled,
            colors = ButtonDefaults.buttonColors(),
            shape = EditorUiTokens.ActionShape
        ) {
            Text(stringResource(if (state.saveFeedbackVisible) {
                R.string.status_save_success_inline
            } else {
                R.string.status_save_button
            }), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.height(EditorUiTokens.SaveToAdvancedDividerGap))
        HorizontalDivider(
            modifier = Modifier.onGloballyPositioned { coordinates ->
                onAdvancedAnchorMeasured?.invoke(with(density) {
                    coordinates.positionInParent().y.toDp()
                })
            },
            color = MaterialTheme.colorScheme.outlineVariant
        )
        Spacer(Modifier.height(EditorUiTokens.AdvancedTitleTopGap))
        Text(
            stringResource(R.string.dialog_advanced_section_title),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(EditorUiTokens.AdvancedRowTopGap))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(EditorUiTokens.ProcessActionGap)
        ) {
            if (state.isScopeSelected) {
                FeedbackButton(
                    onClick = {
                        completeInput()
                        state.actions.toggleScope()
                    },
                    enabled = state.item.scopeKnown,
                    modifier = Modifier.weight(1f).height(rememberEditorControlHeight()),
                    shape = EditorUiTokens.ActionShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                ) { Text(stringResource(R.string.dialog_scope_in_scope), maxLines = 1, overflow = TextOverflow.Ellipsis) }
            } else {
                FeedbackOutlinedButton(
                    onClick = {
                        completeInput()
                        state.actions.toggleScope()
                    },
                    enabled = state.item.scopeKnown,
                    modifier = Modifier.weight(1f).height(rememberEditorControlHeight()),
                    shape = EditorUiTokens.ActionShape
                ) { Text(stringResource(R.string.dialog_scope_apply), maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }
            if (state.isDpisEnabled) {
                FeedbackOutlinedButton(
                    onClick = {
                        completeInput()
                        state.actions.toggleDpisEnabled()
                    },
                    modifier = Modifier.weight(1f).height(rememberEditorControlHeight()),
                    shape = EditorUiTokens.ActionShape,
                ) {
                    Text(stringResource(R.string.dialog_config_disable), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            } else {
                FeedbackButton(
                    onClick = {
                        completeInput()
                        state.actions.toggleDpisEnabled()
                    },
                    modifier = Modifier.weight(1f).height(rememberEditorControlHeight()),
                    shape = EditorUiTokens.ActionShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                ) {
                    Text(stringResource(R.string.dialog_config_disabled), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        Spacer(Modifier.height(EditorUiTokens.DisableActionTopGap))
            FeedbackOutlinedButton(
            onClick = {
                completeInput()
                state.actions.reset()
            },
            modifier = Modifier.fillMaxWidth().height(rememberEditorControlHeight()),
            shape = EditorUiTokens.ActionShape,
            contentPadding = PaddingValues(horizontal = LocalSpacing.current.lg, vertical = LocalSpacing.current.none)
        ) {
            Text(stringResource(R.string.dialog_disable_button), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.height(4.dp))
    }
}

@Composable
internal fun AppConfigDiagnosticButton(
    state: EditorPresentation.State,
    modifier: Modifier = Modifier,
) {
    // AnimatedContent may retain the main page while a child page is entering.
    if (state.destination.isChildPage) return
    val onClick = state.actions.startFeedbackDiagnostic ?: return
    Box(
        modifier = modifier
            .size(EditorUiTokens.FeedbackActionSize)
            .clip(EditorUiTokens.FeedbackActionShape)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, EditorUiTokens.FeedbackActionShape)
            .dpisClickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_bug_report_24),
            contentDescription = stringResource(R.string.feedback_diagnostic_action),
            modifier = Modifier.size(20.dp),
            tint = MaterialTheme.colorScheme.onSecondaryContainer,
        )
    }
}

@Composable
fun AppConfigEditorSessionChip(
    chip: AppConfigEditorChip,
    compact: Boolean,
    modifier: Modifier = Modifier,
    unsavedFeedbackRequest: Int = 0,
) {
    val shakeOffset = remember { Animatable(0f) }
    val handledFeedbackRequest = remember { mutableIntStateOf(0) }
    val animationsEnabled = ValueAnimator.areAnimatorsEnabled()
    LaunchedEffect(chip, unsavedFeedbackRequest, animationsEnabled) {
        shakeOffset.snapTo(0f)
        if (unsavedFeedbackRequest <= 0) {
            handledFeedbackRequest.intValue = 0
            return@LaunchedEffect
        }
        if (unsavedFeedbackRequest <= handledFeedbackRequest.intValue) return@LaunchedEffect
        handledFeedbackRequest.intValue = unsavedFeedbackRequest
        if (chip == AppConfigEditorChip.UNSAVED && animationsEnabled) {
            shakeOffset.animateTo(
                0f,
                animationSpec = keyframes {
                    durationMillis = 260
                    0f at 0
                    (-9f) at 35
                    8f at 75
                    (-6f) at 115
                    4f at 155
                    (-2f) at 195
                    0f at 235
                    0f at 260
                },
            )
        }
    }
    val visibleChip = if (chip == AppConfigEditorChip.NONE) {
        AppConfigEditorChip.UNSAVED
    } else {
        chip
    }
    val prefill = visibleChip == AppConfigEditorChip.PREFILL
    val container = if (prefill) {
        MaterialTheme.colorScheme.secondaryContainer
    } else {
        MaterialTheme.colorScheme.primaryContainer
    }
    val content = if (prefill) {
        MaterialTheme.colorScheme.onSecondaryContainer
    } else {
        MaterialTheme.colorScheme.onPrimaryContainer
    }
    val outline = if (prefill) {
        MaterialTheme.colorScheme.secondary
    } else {
        MaterialTheme.colorScheme.primary
    }
    Surface(
        modifier = modifier
            .alpha(if (chip == AppConfigEditorChip.NONE) 0f else 1f)
            .graphicsLayer { translationX = shakeOffset.value },
        shape = EditorUiTokens.UnsavedBadgeShape,
        color = container,
        contentColor = content,
        border = BorderStroke(1.dp, outline),
    ) {
        Text(
            stringResource(
                if (prefill) R.string.sheet_prefill_badge else R.string.sheet_unsaved_badge,
            ),
            modifier = Modifier.padding(
                horizontal = if (compact) 8.dp else 12.dp,
                vertical = if (compact) 2.dp else 4.dp,
            ),
            style = if (compact) {
                MaterialTheme.typography.labelSmall
            } else {
                MaterialTheme.typography.labelMedium
            },
        )
    }
}
