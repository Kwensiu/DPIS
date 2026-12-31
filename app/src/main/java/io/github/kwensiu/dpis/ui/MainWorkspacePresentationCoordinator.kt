package io.github.kwensiu.dpis.ui

import android.content.res.Configuration
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import io.github.kwensiu.dpis.R
import io.github.kwensiu.dpis.appconfig.AppConfigWizardStore
import io.github.kwensiu.dpis.appconfig.editor.AppConfigEditorChip
import io.github.kwensiu.dpis.appconfig.editor.EditorPresentation
import io.github.kwensiu.dpis.appconfig.ui.AppConfigEditorContent
import io.github.kwensiu.dpis.appconfig.ui.AppConfigEditorOverlay
import io.github.kwensiu.dpis.appconfig.ui.AppConfigEditorSessionChip
import io.github.kwensiu.dpis.ui.editor.EditorUiTokens
import io.github.kwensiu.dpis.appconfig.ui.AppConfigWizardHint
import io.github.kwensiu.dpis.fonts.ui.AppTypefacePickerPage
import io.github.kwensiu.dpis.applist.ui.AppListPresentation
import io.github.kwensiu.dpis.applist.ui.AppListWorkspace
import io.github.kwensiu.dpis.applist.ui.shouldUseAppListTwoPane
import io.github.kwensiu.dpis.fonts.ui.AppHookChainEditorPage
import io.github.kwensiu.dpis.ui.editor.ConfigEditorAnimatedContent
import io.github.kwensiu.dpis.home.HomeWorkspaceState
import io.github.kwensiu.dpis.home.ui.HomeWorkspaceContent
import io.github.kwensiu.dpis.settings.SettingsActions
import io.github.kwensiu.dpis.settings.ui.SettingsWorkspaceContent
import io.github.kwensiu.dpis.templates.TemplateWorkspacePresentationSource
import io.github.kwensiu.dpis.templates.ui.TemplateEditorOverlayHost
import io.github.kwensiu.dpis.templates.ui.TemplateWorkspaceContent
import io.github.kwensiu.dpis.templates.ui.TemplateWorkspacePresentation
import io.github.kwensiu.dpis.tools.SystemFontScaleToolState
import io.github.kwensiu.dpis.tools.ui.ToolsWorkspaceContent
import io.github.kwensiu.dpis.ui.ConfigEditorDestination
import io.github.kwensiu.dpis.ui.MainUiState
import io.github.kwensiu.dpis.ui.design.ComposeMotionTokens
import io.github.kwensiu.dpis.ui.design.dpisClickable
import io.github.kwensiu.dpis.ui.editor.rememberEditorControlHeight
import io.github.kwensiu.dpis.ui.wear.WearAppConfigEditorContent
import io.github.kwensiu.dpis.ui.wear.WearAppListContent
import io.github.kwensiu.dpis.ui.wear.WearHomeWorkspaceContent
import io.github.kwensiu.dpis.ui.wear.WearSettingsWorkspaceContent
import io.github.kwensiu.dpis.ui.wear.WearTemplateWorkspaceContent
import io.github.kwensiu.dpis.ui.wear.WearToolsWorkspaceContent
import io.github.kwensiu.dpis.ui.workspace.LocalWearWorkspaceContentPadding
import io.github.kwensiu.dpis.ui.workspace.PageScrollPositionStore

/** Compose workspace presentation boundary; domain actions remain in MainActivity. */
class MainWorkspacePresentationCoordinator(private val content: Content) {
    interface Content {
        fun homeState(): HomeWorkspaceState
        fun appState(): AppListPresentation.State
        fun appEditorState(): EditorPresentation.State?
        fun toolsState(): SystemFontScaleToolState?
        fun changeToolsPending(percent: Int)
        fun applyTools()
        fun restoreTools()
        fun requestToolsPermission()
        fun settings(): SettingsActions
        fun templateWorkspace(): TemplateWorkspacePresentationSource
    }
    private var appRevision by mutableIntStateOf(0)
    private var homeRevision by mutableIntStateOf(0)
    private var toolsRevision by mutableIntStateOf(0)
    private var toolsExpanded by mutableStateOf(false)
    private var settingsRevision by mutableIntStateOf(0)
    private var templateRevision by mutableIntStateOf(0)
    private val templateEditorOverlayHost = TemplateEditorOverlayHost()
    @Composable fun render(mode: MainUiState.WorkspaceMode, padding: PaddingValues): Boolean {
        val pageScrollPositions = rememberSaveable(saver = PageScrollPositionStore.Saver) {
            PageScrollPositionStore()
        }
        val stateHolder = rememberSaveableStateHolder()
        if (mode == MainUiState.WorkspaceMode.APP) {
            stateHolder.SaveableStateProvider(mode.name) {
                RenderAppWorkspace(padding)
            }
            return true
        }

        Surface(
            modifier = androidx.compose.ui.Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.surfaceContainer,
        ) {
            AnimatedContent(
                targetState = mode,
                transitionSpec = {
                    ContentTransform(
                        targetContentEnter = fadeIn(
                            animationSpec = tween(ComposeMotionTokens.CONTENT_TRANSITION_DURATION_MILLIS)
                        ),
                        initialContentExit = fadeOut(
                            animationSpec = tween(ComposeMotionTokens.PAGE_EXIT_DURATION_MILLIS)
                        ),
                        sizeTransform = null,
                    )
                },
                label = "workspace-page-transition",
            ) { targetMode ->
                stateHolder.SaveableStateProvider(targetMode.name) {
                    RenderWorkspace(targetMode, padding, pageScrollPositions)
                }
            }
        }
        return true
    }

    @Suppress("UNUSED_EXPRESSION") // Snapshot reads observe the Activity-owned presentation.
    @Composable
    private fun RenderAppWorkspace(padding: PaddingValues) {
        appRevision
        CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
            AppListWorkspace(
                state = content.appState(),
                padding = padding,
                editorState = ::readAppEditorState,
            )
        }
    }

    private fun readAppEditorState(): EditorPresentation.State? {
        appRevision
        return content.appEditorState()
    }

    @Composable
    private fun RenderWorkspace(
        mode: MainUiState.WorkspaceMode,
        padding: PaddingValues,
        pageScrollPositions: PageScrollPositionStore,
    ) {
        when (mode) {
            MainUiState.WorkspaceMode.APP -> Unit
            MainUiState.WorkspaceMode.HOME -> {
                homeRevision
                ComposeWorkspaceSurface {
                    HomeWorkspaceContent(content.homeState(), padding, pageScrollPositions)
                }
            }
            MainUiState.WorkspaceMode.TOOLS -> {
                toolsRevision
                ComposeWorkspaceSurface {
                    ToolsWorkspaceContent(
                        content.toolsState(),
                        padding,
                        toolsExpanded,
                        { toolsExpanded = !toolsExpanded },
                        content::changeToolsPending,
                        content::applyTools,
                        content::restoreTools,
                        content::requestToolsPermission,
                        pageScrollPositions,
                    )
                }
            }
            MainUiState.WorkspaceMode.SETTINGS -> {
                settingsRevision
                val settings = content.settings()
                ComposeWorkspaceSurface {
                    SettingsWorkspaceContent(
                        settings.state(),
                        padding,
                        settings::setHooks,
                        settings::setSafeMode,
                        settings::setGlobalLog,
                        settings::setHomeActivationDetection,
                        settings::openNotifications,
                        settings::openLogs,
                        settings::setLauncherHidden,
                        settings::openFontDebug,
                        settings::openFontLibrary,
                        settings::openExperimental,
                        settings::openTheme,
                        settings::setLanguage,
                        settings::openBackup,
                        settings::openCacheManagement,
                        settings::restartOnboarding,
                        settings::openAbout,
                        settings::openDonate,
                        pageScrollPositions,
                    )
                }
            }
            MainUiState.WorkspaceMode.TEMPLATE -> {
                templateRevision
                ComposeWorkspaceSurface {
                    TemplateWorkspaceContent(
                        state = content.templateWorkspace().state(),
                        padding = padding,
                        onQueryChanged = content.templateWorkspace()::changeQuery,
                        onEditorOpened = { quickTemplate, templateId ->
                            content.templateWorkspace().openEditor(quickTemplate, templateId)
                        },
                        onEditorChanged = content.templateWorkspace()::updateEditor,
                        onEditorDestinationChanged = content.templateWorkspace()::updateEditorDestination,
                        onEditorClosed = content.templateWorkspace()::closeEditor,
                        editorOverlayHost = templateEditorOverlayHost,
                        scrollStore = pageScrollPositions,
                    )
                }
            }
        }
    }
    @Suppress("UNUSED_EXPRESSION") // Snapshot reads below subscribe this composable to workspace revisions.
    @Composable fun renderWear(
        mode: MainUiState.WorkspaceMode,
        padding: PaddingValues
    ): Boolean {
        CompositionLocalProvider(LocalWearWorkspaceContentPadding provides padding) {
        when (mode) {
        MainUiState.WorkspaceMode.APP -> { appRevision; WearAppListContent(content.appState()); true }
        MainUiState.WorkspaceMode.HOME -> { homeRevision; WearHomeWorkspaceContent(content.homeState()); true }
        MainUiState.WorkspaceMode.TOOLS -> {
            toolsRevision
            WearToolsWorkspaceContent(content.toolsState(), content::changeToolsPending, content::applyTools, content::restoreTools, content::requestToolsPermission)
            true
        }
        MainUiState.WorkspaceMode.SETTINGS -> {
            settingsRevision
            val settings = content.settings()
            WearSettingsWorkspaceContent(
                settings.state(),
                settings::setHooks,
                settings::setSafeMode,
                settings::setGlobalLog,
                settings::setHomeActivationDetection,
                settings::openNotifications,
                settings::openLogs,
                settings::setLauncherHidden,
                settings::openFontLibrary,
                settings::openExperimental,
                settings::openTheme,
                settings::openLanguage,
                settings::openBackup,
                settings::openCacheManagement,
                settings::openAbout
            )
            true
        }
        MainUiState.WorkspaceMode.TEMPLATE -> {
            templateRevision
            WearTemplateWorkspaceContent(
                state = content.templateWorkspace().state(),
                onEditorChanged = content.templateWorkspace()::updateEditor,
                onDestinationChanged = content.templateWorkspace()::updateEditorDestination,
                onEditorClosed = content.templateWorkspace()::closeEditor
            )
            true
        }
        }
        }
        return true
    }
    fun refreshApps() { appRevision++ }
    fun refreshHome() { homeRevision++ }
    fun refreshTools(collapse: Boolean = false) { if (collapse) toolsExpanded = false; toolsRevision++ }
    fun refreshSettings() { settingsRevision++ }
    fun refreshTemplates() { templateRevision++ }
    @Composable fun hasWearDetail(mode: MainUiState.WorkspaceMode): Boolean = when (mode) {
        MainUiState.WorkspaceMode.APP -> { appRevision; content.appEditorState() != null }
        MainUiState.WorkspaceMode.TEMPLATE -> {
            templateRevision
            content.templateWorkspace().state().detailKind != TemplateWorkspacePresentation.DetailKind.NONE
        }
        else -> false
    }
    @Composable fun RenderAppEditorOverlay(mode: MainUiState.WorkspaceMode, wear: Boolean = false) {
        if (mode != MainUiState.WorkspaceMode.APP) return
        if (wear) {
            readAppEditorState()?.let { WearAppConfigEditorContent(it) }
        } else {
            BoxWithConstraints(androidx.compose.ui.Modifier.fillMaxSize()) {
                val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
                if (shouldUseAppListTwoPane(isLandscape, maxWidth)) return@BoxWithConstraints
                val editorState = readAppEditorState() ?: return@BoxWithConstraints
                RenderPhoneAppEditor(editorState)
            }
        }
    }

    @Composable
    private fun RenderPhoneAppEditor(editorState: EditorPresentation.State) {
        val editorControlHeight = rememberEditorControlHeight()
        val context = LocalContext.current
        var showAdvancedHint by remember(editorState.item.packageName) {
            mutableStateOf(AppConfigWizardStore.shouldShowAdvancedHint(context))
        }
        AppConfigEditorOverlay(
            onDismissRequest = editorState.actions::close,
            destination = editorState.destination,
            onReturnToMain = {
                editorState.actions.navigate(editorState.destination.backDestination())
            },
            topChrome = {
                // This is deliberately visual-only chrome. The sheet owns its drag gesture;
                // the short bar switches to the legacy unsaved badge without becoming an
                // interactive state control.
                Box(
                    modifier = androidx.compose.ui.Modifier
                        .fillMaxWidth()
                        .height(EditorUiTokens.TopChromeHeight)
                ) {
                    if (editorState.chip != AppConfigEditorChip.NONE) {
                        AppConfigEditorSessionChip(
                            chip = editorState.chip,
                            compact = false,
                            modifier = androidx.compose.ui.Modifier.align(Alignment.Center),
                            unsavedFeedbackRequest = editorState.unsavedFeedbackRequest,
                        )
                    } else {
                        Box(
                            modifier = androidx.compose.ui.Modifier
                                .align(Alignment.Center)
                                .width(EditorUiTokens.TopChromeIndicatorWidth)
                                .height(EditorUiTokens.TopChromeIndicatorHeight)
                                .clip(EditorUiTokens.TopChromeIndicatorShape)
                                .background(MaterialTheme.colorScheme.onSurfaceVariant)
                        )
                    }
                    if (!editorState.destination.isChildPage) Box(
                        modifier = androidx.compose.ui.Modifier
                            // Keep the diagnostic action on the same center line as the
                            // visual white bar; it is not independently top-aligned chrome.
                            .align(Alignment.CenterEnd)
                            .padding(end = 20.dp)
                            .size(EditorUiTokens.FeedbackActionSize)
                            .clip(EditorUiTokens.FeedbackActionShape)
                            .border(
                                1.dp,
                                MaterialTheme.colorScheme.outlineVariant,
                                EditorUiTokens.FeedbackActionShape
                            )
                            .dpisClickable(
                                role = Role.Button,
                                onClick = editorState.actions::startFeedbackDiagnostic,
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_bug_report_24),
                            contentDescription = stringResource(R.string.feedback_diagnostic_action),
                            modifier = androidx.compose.ui.Modifier.size(20.dp),
                            tint = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    }
                }
            },
            content = { onAdvancedAnchorMeasured, isExpanded, onReturnFromChild ->
                ConfigEditorAnimatedContent(
                    destination = editorState.destination,
                    // Expanded sheets ignore the peek anchor, so their destination content owns
                    // height. Partially expanded sheets keep that ownership in the peek anchor.
                    // Keep all child pages on the same transition path. The active destination
                    // owns pointer input while the outgoing page is clipped to shared bounds.
                    // This full-width sheet is the stable viewport for the transition. Clipping
                    // to AnimatedContent's changing size cuts off the outgoing page while its
                    // horizontal exit is still running and makes the sheet appear to jump.
                    clipContentToAnimatedBounds = false,
                    // Returning to MAIN must not animate the fixed child viewport down through
                    // AnimatedContent; the sheet already owns the return height transition.
                    // SheetState owns the vertical transition. Keeping AnimatedContent's size
                    // transform snapped prevents a child list remeasurement from becoming a
                    // second sheet-height animation during return.
                    animateSize = false,
                    mainContent = {
                        AppConfigEditorContent(
                            editorState,
                            onAdvancedAnchorMeasured = { measuredAnchor ->
                                // The main page can remain composed while a child page enters.
                                // Only MAIN may establish the collapsed editor anchor.
                                if (editorState.destination == ConfigEditorDestination.MAIN) {
                                    onAdvancedAnchorMeasured(
                                        measuredAnchor + if (!isExpanded) {
                                            (editorControlHeight -
                                                EditorUiTokens.ActionHeight)
                                                .coerceAtLeast(0.dp)
                                        } else {
                                            0.dp
                                        }
                                    )
                                }
                            },
                            showInlineUnsavedBadge = false,
                        )
                    },
                    hookContent = {
                        AppHookChainEditorPage(
                            state = editorState,
                            // Hook pages use a stable viewport, so only the page transition itself
                            // animates; the outer sheet does not receive a transient height signal.
                            onBack = onReturnFromChild,
                        )
                    },
                    typefaceContent = {
                        AppTypefacePickerPage(
                            selectedTypefaceId = editorState.draft.selectedTypefaceId ?: "",
                            onTypefaceSelected = { typefaceId ->
                                editorState.actions.updateTypeface(typefaceId ?: "")
                                onReturnFromChild()
                            },
                            onBack = onReturnFromChild,
                        )
                    }
                )
            },
            overlayContent = {
                if (showAdvancedHint && !editorState.destination.isChildPage) {
                    AppConfigWizardHint(
                        modifier = androidx.compose.ui.Modifier.align(Alignment.TopCenter),
                        onDismiss = {
                            AppConfigWizardStore.markAdvancedHintDismissed(context)
                            showAdvancedHint = false
                        },
                    )
                }
            }
        )
    }
    @Composable fun RenderTemplateEditorOverlay(mode: MainUiState.WorkspaceMode, wear: Boolean = false) {
        if (mode != MainUiState.WorkspaceMode.TEMPLATE || wear) return
        templateRevision
        templateEditorOverlayHost.content.value?.invoke()
    }
}

/** Supplies the Material content color for unframed workspace titles and empty states. */
@Composable
private fun ComposeWorkspaceSurface(content: @Composable () -> Unit) {
    Surface(
        modifier = androidx.compose.ui.Modifier.fillMaxSize(),
        // The workspace transition owns only page content. Keeping this carrier
        // transparent prevents the shared page background from fading with it.
        color = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onSurface,
        content = content
    )
}

