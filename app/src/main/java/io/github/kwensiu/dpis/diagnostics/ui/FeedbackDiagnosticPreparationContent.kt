package io.github.kwensiu.dpis.diagnostics.ui

import android.animation.ValueAnimator
import android.os.SystemClock
import android.graphics.drawable.Drawable
import android.widget.ImageView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.MarqueeAnimationMode
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.HorizontalDivider
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Surface
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import io.github.kwensiu.dpis.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import android.text.format.Formatter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import io.github.kwensiu.dpis.ui.appicon.rememberInstalledAppIcon

import io.github.kwensiu.dpis.diagnostics.DiagnosticPhase
import io.github.kwensiu.dpis.diagnostics.DiagnosticPackageCache
import io.github.kwensiu.dpis.ui.dialog.DialogColumn
import io.github.kwensiu.dpis.ui.dialog.DialogTitle
import io.github.kwensiu.dpis.ui.dialog.ModalDialog
import io.github.kwensiu.dpis.ui.design.rememberClickAction
import io.github.kwensiu.dpis.ui.editor.FeedbackButton
import io.github.kwensiu.dpis.ui.editor.FeedbackFilterChip
import io.github.kwensiu.dpis.ui.editor.FeedbackIconButton
import io.github.kwensiu.dpis.ui.editor.FeedbackOutlinedButton
import io.github.kwensiu.dpis.ui.editor.FeedbackSwitch
import io.github.kwensiu.dpis.ui.editor.FeedbackTextButton
import io.github.kwensiu.dpis.ui.editor.HorizontalScrollWithEdgeFade
import io.github.kwensiu.dpis.ui.editor.rememberTextInputFocusBoundary
import io.github.kwensiu.dpis.ui.editor.reportTextInputFocusBounds
import io.github.kwensiu.dpis.ui.editor.textInputFocusBehavior
import io.github.kwensiu.dpis.ui.workspace.AnimatedConditionalItem
import io.github.kwensiu.dpis.ui.workspace.PageSectionLabel
import io.github.kwensiu.dpis.ui.workspace.SecondaryPageScaffold
import io.github.kwensiu.dpis.ui.workspace.ToolbarIconButton
import io.github.kwensiu.dpis.ui.workspace.dpisSegmentedShapes
import io.github.kwensiu.dpis.ui.workspace.pageTitleStart
import io.github.kwensiu.dpis.ui.workspace.segmentedRowColors

private const val MIN_DIAGNOSTIC_DURATION_SECONDS = 1
private const val MAX_DIAGNOSTIC_DURATION_SECONDS = 86_400
private const val DEFAULT_DIAGNOSTIC_DURATION_SECONDS = 30
private const val LSPOSED_CHECKING = 0
private const val LSPOSED_NO_PERMISSION = 1
private const val LSPOSED_NO_LOGS = 2
private const val LSPOSED_NO_VALID_LOGS = 3
private const val LSPOSED_AVAILABLE = 4

class FeedbackDiagnosticPreparationPresentation(
    initialState: State,
    private val onBack: () -> Unit,
    private val onStart: () -> Unit,
    private val onStop: () -> Unit,
    private val onSave: () -> Unit,
    private val onShare: () -> Unit,
    private val onRefreshRootPermission: () -> Unit,
    private val onRefreshLsposedAvailability: () -> Unit,
    private val onExplainLsposedUnavailable: () -> Unit,
    private val onCopyPackagePath: (String) -> Unit,
    private val onRestartAppChanged: (Boolean) -> Unit,
    private val onBackToStopChanged: (Boolean) -> Unit,
    private val onDurationEnabledChanged: (Boolean) -> Unit,
    private val onDurationSecondsChanged: (Int) -> Unit,
    private val onRefreshCachedPackages: (((List<DiagnosticPackageCache.Entry>) -> Unit) -> Unit) = {},
    private val onCachedPackageAction: (DiagnosticPackageCache.Entry, CachedPackageAction) -> Unit = { _, _ -> },
) {
    var state: State by mutableStateOf(initialState)
        private set
    var recordingBackAttemptCount by mutableIntStateOf(0)
        private set

    fun show(state: State) {
        this.state = state
    }

    fun updateEnvironment(
        rootStatus: String,
        logStatus: String,
        lsposedStatus: String,
        lsposedAvailabilityCode: Int,
        lsposedExplanation: String,
        startEnabled: Boolean,
    ) {
        state = state.copy(
            rootStatus = rootStatus,
            logStatus = logStatus,
            lsposedStatus = lsposedStatus,
            lsposedAvailabilityCode = lsposedAvailabilityCode,
            lsposedExplanation = lsposedExplanation,
            startEnabled = startEnabled,
        )
    }

    fun back() = onBack()

    fun rejectBackWhileRecording() {
        recordingBackAttemptCount++
    }

    fun start() {
        resetForRestart()
        onStart()
    }

    fun stop() = onStop()

    fun save() = onSave()

    fun share() = onShare()

    fun refreshCachedPackages() {
        onRefreshCachedPackages.invoke { packages ->
            state = state.copy(cachedPackages = packages)
        }
    }

    fun cachedPackageAction(entry: DiagnosticPackageCache.Entry, action: CachedPackageAction) {
        onCachedPackageAction(entry, action)
        if (action == CachedPackageAction.DELETE) refreshCachedPackages()
    }

    fun refreshRootPermission() = onRefreshRootPermission()

    fun refreshLsposedAvailability() = onRefreshLsposedAvailability()

    fun explainLsposedAvailability() = onExplainLsposedUnavailable()

    fun lsposedAvailabilityCode(): Int = state.lsposedAvailabilityCode

    fun lsposedExplanation(): String = state.lsposedExplanation

    fun lsposedStatus(): String = state.lsposedStatus

    fun rootStatus(): String = state.rootStatus

    fun logStatus(): String = state.logStatus

    fun isStartEnabled(): Boolean = state.startEnabled

    fun setStartEnabled(enabled: Boolean) {
        state = state.copy(startEnabled = enabled)
    }

    fun copyPackagePath(path: String) = onCopyPackagePath(path)

    fun invalidatePackageIf(file: java.io.File) {
        if (state.phase == DiagnosticPhase.READY &&
            (state.packagePath == file.absolutePath || state.packageFileName == file.name)
        ) {
            resetForRestart()
        }
    }

    fun setRestartAppEnabled(enabled: Boolean) {
        state = state.copy(restartAppEnabled = enabled)
        onRestartAppChanged(enabled)
    }

    fun setBackToStopEnabled(enabled: Boolean) {
        state = state.copy(backToStopEnabled = enabled)
        onBackToStopChanged(enabled)
    }

    fun setDurationEnabled(enabled: Boolean) {
        state = state.copy(durationEnabled = enabled)
        onDurationEnabledChanged(enabled)
    }

    fun isPerfettoEnabled(): Boolean = state.perfettoEnabled

    fun setPerfettoEnabled(enabled: Boolean) {
        state = state.copy(perfettoEnabled = enabled)
    }


    fun selectDuration(seconds: Int) {
        if (seconds in MIN_DIAGNOSTIC_DURATION_SECONDS..MAX_DIAGNOSTIC_DURATION_SECONDS) {
            state = state.copy(durationSeconds = seconds)
            onDurationSecondsChanged(seconds)
        }
    }

    fun markRecording(startedAtElapsedMillis: Long = SystemClock.elapsedRealtime()) {
        state = state.copy(
            phase = DiagnosticPhase.CAPTURING,
            recordingStartedAtMillis = startedAtElapsedMillis,
            packageFileName = "",
            packagePath = "",
            packageMetadata = "",
            outputEntries = emptyList(),
        )
    }

    fun markStopping() {
        state = state.copy(phase = DiagnosticPhase.FINISHING)
    }

    fun markStartFailed() {
        state = state.copy(phase = DiagnosticPhase.PREPARING)
    }

    fun markPackaging() {
        state = state.copy(phase = DiagnosticPhase.PACKAGING)
    }

    fun showReady(
        fileName: String,
        packagePath: String,
        metadata: String,
        outputEntries: List<OutputEntry>,
    ) {
        state = state.copy(
            phase = DiagnosticPhase.READY,
            packageFileName = fileName,
            packagePath = packagePath,
            packageMetadata = metadata,
            outputEntries = outputEntries,
        )
    }

    fun resetForRestart() {
        state = state.copy(
            phase = DiagnosticPhase.PREPARING,
            packageFileName = "",
            packagePath = "",
            packageMetadata = "",
            outputEntries = emptyList(),
        )
    }

    fun showPackagingFailed() {
        resetForRestart()
    }

    data class State(
        val appLabel: String,
        val packageName: String,
        val appIcon: Drawable?,
        val versionName: String,
        val rootStatus: String,
        val logStatus: String,
        val lsposedStatus: String,
        val lsposedAvailabilityCode: Int,
        val lsposedExplanation: String,
        val startEnabled: Boolean,
        val phase: DiagnosticPhase = DiagnosticPhase.PREPARING,
        val packageFileName: String = "",
        val packagePath: String = "",
        val packageMetadata: String = "",
        val outputEntries: List<OutputEntry> = emptyList(),
        val durationEnabled: Boolean = false,
        val durationSeconds: Int = DEFAULT_DIAGNOSTIC_DURATION_SECONDS,
        val perfettoEnabled: Boolean = false,
        val restartAppEnabled: Boolean = true,
        val backToStopEnabled: Boolean = true,
        val recordingStartedAtMillis: Long = 0L,
        val cachedPackages: List<DiagnosticPackageCache.Entry> = emptyList(),
    )

    enum class CachedPackageAction { SAVE, SHARE, DELETE }

    data class OutputEntry(
        val fileName: String,
        val metadata: String,
    )

}

@Composable
fun FeedbackDiagnosticPreparationContent(
    presentation: FeedbackDiagnosticPreparationPresentation,
) {
    val state = presentation.state
    var cacheDialogVisible by rememberSaveable { mutableStateOf(false) }
    var bottomBarHeightPx by remember { mutableIntStateOf(0) }
    val bottomBarHeight = with(LocalDensity.current) { bottomBarHeightPx.toDp() }
    Surface(
        modifier = Modifier.fillMaxSize(),
        // Keep diagnostics on the same page surface as the other secondary pages.
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        SecondaryPageScaffold(
            titleRes = R.string.feedback_diagnostic_action,
            onBack = presentation::back,
            actions = {
                ToolbarIconButton(
                    iconRes = R.drawable.ic_history_24,
                    descriptionRes = R.string.feedback_diagnostic_cache_action,
                ) {
                    cacheDialogVisible = true
                }
            },
            bottomBar = {
                val completed = state.phase == DiagnosticPhase.READY
                val animationsEnabled = ValueAnimator.areAnimatorsEnabled()
                val motionEffects = if (animationsEnabled) {
                    MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
                } else {
                    snap()
                }
                val bottomModifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 12.dp)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .onSizeChanged { bottomBarHeightPx = it.height }
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    Color.Transparent,
                                    MaterialTheme.colorScheme.surfaceContainer,
                                ),
                            ),
                        )
                        .padding(top = 20.dp),
                ) {
                    Row(
                        modifier = bottomModifier,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        AnimatedVisibility(
                            visible = completed,
                            enter = if (animationsEnabled) {
                                fadeIn(motionEffects) +
                                    expandHorizontally(
                                        expandFrom = Alignment.End,
                                        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
                                    ) +
                                    slideInHorizontally(
                                        initialOffsetX = { it / 2 },
                                        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
                                    )
                            } else {
                                EnterTransition.None
                            },
                            exit = if (animationsEnabled) {
                                fadeOut(motionEffects) +
                                    shrinkHorizontally(
                                        shrinkTowards = Alignment.End,
                                        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
                                    ) +
                                    slideOutHorizontally(
                                        targetOffsetX = { it / 2 },
                                        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
                                    )
                            } else {
                                ExitTransition.None
                            },
                        ) {
                            CacheRoundAction(
                                iconRes = R.drawable.ic_save_24,
                                descriptionRes = R.string.feedback_diagnostic_save_action,
                                onClick = presentation::save,
                            )
                        }
                        DiagnosticBottomPrimaryAction(
                            phase = state.phase,
                            startEnabled = state.startEnabled,
                            recordingStartedAtMillis = state.recordingStartedAtMillis,
                            recordingBackAttemptCount = presentation.recordingBackAttemptCount,
                            onStart = presentation::start,
                            onStop = presentation::stop,
                            modifier = Modifier.weight(1f),
                            animationsEnabled = animationsEnabled,
                        )
                        AnimatedVisibility(
                            visible = completed,
                            enter = if (animationsEnabled) {
                                fadeIn(motionEffects) +
                                    expandHorizontally(
                                        expandFrom = Alignment.Start,
                                        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
                                    ) +
                                    slideInHorizontally(
                                        initialOffsetX = { -it / 2 },
                                        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
                                    )
                            } else {
                                EnterTransition.None
                            },
                            exit = if (animationsEnabled) {
                                fadeOut(motionEffects) +
                                    shrinkHorizontally(
                                        shrinkTowards = Alignment.Start,
                                        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
                                    ) +
                                    slideOutHorizontally(
                                        targetOffsetX = { -it / 2 },
                                        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
                                    )
                            } else {
                                ExitTransition.None
                            },
                        ) {
                            CacheRoundAction(
                                iconRes = R.drawable.ic_share_24,
                                descriptionRes = R.string.feedback_diagnostic_share_action,
                                onClick = presentation::share,
                            )
                        }
                    }
                }
            },
            extraBottomPadding = bottomBarHeight + 24.dp,
            contentHorizontalPadding = 20.dp,
        ) {
            diagnosticPageItems(state, presentation)
        }
    }
    LaunchedEffect(cacheDialogVisible, presentation) {
        if (cacheDialogVisible) presentation.refreshCachedPackages()
    }
    if (cacheDialogVisible) {
        DiagnosticPackageCacheDialog(
            state = state,
            onDismiss = { cacheDialogVisible = false },
            onAction = presentation::cachedPackageAction,
        )
    }
}

@Composable
private fun DiagnosticPackageCacheDialog(
    state: FeedbackDiagnosticPreparationPresentation.State,
    onDismiss: () -> Unit,
    onAction: (DiagnosticPackageCache.Entry, FeedbackDiagnosticPreparationPresentation.CachedPackageAction) -> Unit,
) {
    val context = LocalContext.current
    val (currentPackages, otherPackages) = remember(state.cachedPackages, state.packageName) {
        state.cachedPackages.partition { it.packageName == state.packageName }
    }
    val dateFormatter = remember { SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()) }
    val appLabels by produceState<Map<String, String>>(emptyMap(), state.cachedPackages) {
        value = withContext(Dispatchers.IO) {
            state.cachedPackages.asSequence()
                .map { it.packageName }
                .distinct()
                .associateWith { packageName ->
                    runCatching {
                        context.packageManager.getApplicationLabel(
                            context.packageManager.getApplicationInfo(packageName, 0),
                        ).toString()
                    }.getOrDefault(packageName)
                }
        }
    }
    ModalDialog(onDismissRequest = onDismiss) {
        DialogColumn(
            title = { DialogTitle(stringResource(R.string.feedback_diagnostic_cache_title)) },
            actions = {
                FeedbackTextButton(onClick = onDismiss) {
                    Text(stringResource(R.string.dialog_close_button))
                }
            },
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 480.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (state.cachedPackages.isEmpty()) {
                    Text(
                        stringResource(R.string.feedback_diagnostic_cache_empty),
                        modifier = Modifier.padding(vertical = 12.dp),
                    )
                } else {
                    if (currentPackages.isNotEmpty()) {
                        Text(
                            stringResource(R.string.feedback_diagnostic_cache_current_app),
                            style = MaterialTheme.typography.titleSmall,
                        )
                        currentPackages.forEach { entry ->
                            DiagnosticCachedPackageRow(entry, dateFormatter, context, appLabels[entry.packageName] ?: entry.packageName, onAction)
                        }
                    }
                    if (otherPackages.isNotEmpty()) {
                        Text(
                            stringResource(R.string.feedback_diagnostic_cache_other_apps),
                            style = MaterialTheme.typography.titleSmall,
                        )
                        otherPackages.forEach { entry ->
                            DiagnosticCachedPackageRow(entry, dateFormatter, context, appLabels[entry.packageName] ?: entry.packageName, onAction)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DiagnosticCachedPackageRow(
    entry: DiagnosticPackageCache.Entry,
    dateFormatter: SimpleDateFormat,
    context: android.content.Context,
    appLabel: String,
    onAction: (DiagnosticPackageCache.Entry, FeedbackDiagnosticPreparationPresentation.CachedPackageAction) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.large)
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(appLabel, style = MaterialTheme.typography.titleSmall)
        Text(entry.packageName, style = MaterialTheme.typography.bodySmall)
        Text(
            "${dateFormatter.format(Date(entry.lastModified))} · " +
                Formatter.formatFileSize(context, entry.sizeBytes),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
        ) {
            CacheRowAction(R.drawable.ic_save_24, R.string.feedback_diagnostic_cache_export) {
                onAction(entry, FeedbackDiagnosticPreparationPresentation.CachedPackageAction.SAVE)
            }
            CacheRowAction(R.drawable.ic_share_24, R.string.feedback_diagnostic_cache_share) {
                onAction(entry, FeedbackDiagnosticPreparationPresentation.CachedPackageAction.SHARE)
            }
            CacheRowAction(R.drawable.ic_delete_24, R.string.feedback_diagnostic_cache_delete) {
                onAction(entry, FeedbackDiagnosticPreparationPresentation.CachedPackageAction.DELETE)
            }
        }
    }
}

@Composable
private fun CacheRowAction(iconRes: Int, descriptionRes: Int, onClick: () -> Unit) {
    FeedbackIconButton(onClick = onClick) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = stringResource(descriptionRes),
        )
    }
}

@Composable
@OptIn(ExperimentalMaterial3Api::class)
private fun CacheRoundAction(
    iconRes: Int,
    descriptionRes: Int,
    onClick: () -> Unit,
) {
    val description = stringResource(descriptionRes)
    val hapticClick = rememberClickAction(onClick)
    TooltipBox(
        positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Above),
        tooltip = { PlainTooltip { Text(description) } },
        state = rememberTooltipState(),
    ) {
        FilledTonalIconButton(
            onClick = hapticClick,
            modifier = Modifier.size(56.dp),
            shape = CircleShape,
            colors = IconButtonDefaults.filledTonalIconButtonColors(
                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            ),
        ) {
            Icon(painterResource(iconRes), contentDescription = description)
        }
    }
}

@Composable
private fun DiagnosticPackagingActionButton(modifier: Modifier = Modifier) {
    val animationsEnabled = ValueAnimator.areAnimatorsEnabled()
    FeedbackButton(
        onClick = {},
        enabled = false,
        modifier = modifier.fillMaxWidth().height(56.dp),
        shape = RoundedCornerShape(16.dp),
        colors = ButtonDefaults.buttonColors(
            disabledContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        ),
        contentPadding = PaddingValues(horizontal = 16.dp),
    ) {
        if (animationsEnabled) {
            CircularProgressIndicator(
                modifier = Modifier.size(18.dp),
                strokeWidth = 2.dp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            Icon(painterResource(R.drawable.ic_hourglass_check_24), contentDescription = null)
        }
        Text(
            stringResource(R.string.feedback_diagnostic_packaging_button),
            modifier = Modifier.padding(start = 8.dp),
        )
    }
}

@Composable
private fun DiagnosticActionButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    text: String,
    containerColor: Color = MaterialTheme.colorScheme.surfaceBright,
    contentColor: Color = MaterialTheme.colorScheme.onSurface,
    borderColor: Color = MaterialTheme.colorScheme.outlineVariant,
) {
    FeedbackOutlinedButton(
        onClick = onClick,
        modifier = modifier.height(48.dp),
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, borderColor),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = containerColor,
            contentColor = contentColor,
        ),
        contentPadding = PaddingValues(horizontal = 16.dp),
    ) {
        Text(text)
    }
}


@Composable
private fun DiagnosticBottomPrimaryAction(
    phase: DiagnosticPhase,
    startEnabled: Boolean,
    recordingStartedAtMillis: Long,
    recordingBackAttemptCount: Int,
    onStart: () -> Unit,
    onStop: () -> Unit,
    modifier: Modifier,
    animationsEnabled: Boolean,
) {
    val contentAnimation = if (animationsEnabled) {
        MaterialTheme.motionScheme.fastSpatialSpec<IntSize>()
    } else {
        snap()
    }
    val animatedModifier = modifier.animateContentSize(animationSpec = contentAnimation)
    if (phase == DiagnosticPhase.PACKAGING) {
        DiagnosticPackagingActionButton(modifier = animatedModifier)
    } else {
        DiagnosticRecordingActionButton(
            phase = phase,
            startEnabled = startEnabled,
            recordingStartedAtMillis = recordingStartedAtMillis,
            recordingBackAttemptCount = recordingBackAttemptCount,
            onStart = onStart,
            onStop = onStop,
            modifier = animatedModifier,
            animationsEnabled = animationsEnabled,
        )
    }
}

@Composable
private fun DiagnosticRecordingActionButton(
    phase: DiagnosticPhase,
    startEnabled: Boolean,
    recordingStartedAtMillis: Long,
    recordingBackAttemptCount: Int = 0,
    onStart: () -> Unit,
    onStop: () -> Unit,
    modifier: Modifier = Modifier,
    animationsEnabled: Boolean = ValueAnimator.areAnimatorsEnabled(),
) {
    var elapsedMillis by remember { mutableLongStateOf(0L) }
    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(phase, recordingStartedAtMillis, lifecycleOwner) {
        if (phase == DiagnosticPhase.CAPTURING) {
            lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (true) {
                    elapsedMillis =
                        (SystemClock.elapsedRealtime() - recordingStartedAtMillis).coerceAtLeast(0L)
                    delay(1_000L)
                }
            }
        } else {
            elapsedMillis = 0L
        }
    }
    val recording = phase == DiagnosticPhase.CAPTURING
    val stopping = phase == DiagnosticPhase.FINISHING
    val shake = remember { Animatable(0f) }
    val shakeSpec = MaterialTheme.motionScheme.fastSpatialSpec<Float>()
    LaunchedEffect(recordingBackAttemptCount) {
        if (recordingBackAttemptCount > 0 && animationsEnabled) {
            shake.animateTo(-1f, shakeSpec)
            shake.animateTo(1f, shakeSpec)
            shake.animateTo(-1f, shakeSpec)
            shake.animateTo(0f, shakeSpec)
        }
    }
    val active = recording || stopping
    val containerColor by animateColorAsState(
        targetValue = if (active) {
            MaterialTheme.colorScheme.errorContainer
        } else {
            MaterialTheme.colorScheme.primary
        },
        animationSpec = if (animationsEnabled) {
            MaterialTheme.motionScheme.defaultEffectsSpec()
        } else {
            snap()
        },
        label = "diagnostic recording button color",
    )
    val contentColor by animateColorAsState(
        targetValue = if (active) {
            MaterialTheme.colorScheme.onErrorContainer
        } else {
            MaterialTheme.colorScheme.onPrimary
        },
        animationSpec = if (animationsEnabled) {
            MaterialTheme.motionScheme.defaultEffectsSpec()
        } else {
            snap()
        },
        label = "diagnostic recording button content color",
    )
    val cornerRadius by animateDpAsState(
        targetValue = if (active) 16.dp else 18.dp,
        animationSpec = if (animationsEnabled) {
            MaterialTheme.motionScheme.fastSpatialSpec()
        } else {
            snap()
        },
        label = "diagnostic recording button shape",
    )
    FeedbackButton(
        onClick = if (recording) onStop else onStart,
        enabled = if (active) recording else startEnabled,
        modifier = modifier
            .fillMaxWidth()
            .height(56.dp)
            .offset(x = 10.dp * shake.value),
        shape = RoundedCornerShape(cornerRadius),
        colors = ButtonDefaults.buttonColors(
            containerColor = containerColor,
            contentColor = contentColor,
            disabledContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        ),
        contentPadding = PaddingValues(horizontal = 16.dp),
    ) {
        Row(
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (active) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .background(contentColor, CircleShape),
                )
            }
            Text(
                text = when {
                    recording -> stringResource(
                        R.string.feedback_diagnostic_stop_recording_button,
                        formatRecordingDuration(elapsedMillis),
                    )
                    stopping -> stringResource(R.string.feedback_diagnostic_stopping_button)
                    phase == DiagnosticPhase.READY ->
                        stringResource(R.string.feedback_diagnostic_record_again)
                    else -> stringResource(R.string.feedback_diagnostic_start_recording_button)
                },
                modifier = Modifier.padding(start = if (active) 8.dp else 0.dp),
            )
        }
    }
}

private fun formatRecordingDuration(durationMillis: Long): String {
    val totalSeconds = durationMillis / 1_000L
    return "%02d:%02d".format(totalSeconds / 60L, totalSeconds % 60L)
}

private fun LazyListScope.diagnosticPageItems(
    state: FeedbackDiagnosticPreparationPresentation.State,
    presentation: FeedbackDiagnosticPreparationPresentation,
) {
        item {
            Text(
                text = stringResource(R.string.feedback_diagnostic_preparation_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.pageTitleStart(),
            )
        }
        item { DiagnosticSection(R.string.feedback_diagnostic_target_section) { TargetRow(state) } }
        item { EnvironmentSection(state, presentation) }
        item { DiagnosticSessionSection(state, presentation) }
    item { DiagnosticPerfettoSection(state, presentation) }
        item { DiagnosticPhaseSection(state, presentation) }
}

@Composable
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
private fun DiagnosticSection(
    titleRes: Int,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column {
        PageSectionLabel(stringResource(titleRes))
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
            content = content,
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun TargetRow(
    state: FeedbackDiagnosticPreparationPresentation.State,
) {
    val appIcon = rememberInstalledAppIcon(state.packageName, state.appIcon)
    SegmentedListItem(
        onClick = {},
        shapes = dpisSegmentedShapes(0, 1),
        colors = segmentedRowColors(),
        verticalAlignment = Alignment.CenterVertically,
        leadingContent = { DiagnosticTargetAppIcon(appIcon) },
        content = {
            Text(state.appLabel, style = MaterialTheme.typography.titleMedium)
        },
        supportingContent = {
            Column {
                if (state.versionName.isNotBlank()) {
                    Text("v${state.versionName}", style = MaterialTheme.typography.bodyMedium)
                }
                Text(state.packageName, style = MaterialTheme.typography.bodyMedium)
            }
        },
    )
}

@Composable
private fun DiagnosticTargetAppIcon(appIcon: Drawable?) {
    Box(
        modifier = Modifier
            .size(40.dp)
            .clip(RoundedCornerShape(10.dp))
            // A container is only visible while the package icon has not resolved.
            .then(
                if (appIcon == null) {
                    Modifier.background(MaterialTheme.colorScheme.surfaceBright)
                } else {
                    Modifier
                }
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (appIcon != null) {
            AndroidView(
                factory = { context ->
                    ImageView(context).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
                },
                update = { it.setImageDrawable(appIcon) },
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Icon(painterResource(R.drawable.ic_android_24), null)
        }
    }
}

@Composable
private fun EnvironmentSection(
    state: FeedbackDiagnosticPreparationPresentation.State,
    presentation: FeedbackDiagnosticPreparationPresentation,
) {
    DiagnosticSection(R.string.feedback_diagnostic_environment_section) {
        DiagnosticRootPermissionRow(state, presentation)
        DiagnosticLogOutputRow(state.logStatus)
        DiagnosticLsposedRow(state, presentation)
    }
}

@Composable
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
private fun DiagnosticRootPermissionRow(
    state: FeedbackDiagnosticPreparationPresentation.State,
    presentation: FeedbackDiagnosticPreparationPresentation,
) {
    SegmentedListItem(
        onClick = presentation::refreshRootPermission,
        shapes = dpisSegmentedShapes(0, 3),
        colors = segmentedRowColors(),
        verticalAlignment = Alignment.CenterVertically,
        leadingContent = { Icon(painterResource(R.drawable.ic_shield_24), null) },
        content = { Text(stringResource(R.string.feedback_diagnostic_root_status)) },
        supportingContent = { Text(state.rootStatus) },
    )
}

@Composable
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
private fun DiagnosticLogOutputRow(status: String) {
    SegmentedListItem(
        onClick = {},
        shapes = dpisSegmentedShapes(1, 3),
        colors = segmentedRowColors(),
        verticalAlignment = Alignment.CenterVertically,
        leadingContent = { Icon(painterResource(R.drawable.ic_view_kanban_24), null) },
        content = { Text(stringResource(R.string.feedback_diagnostic_log_status)) },
        supportingContent = { Text(status) },
        // This switch represents the session policy. It is visible but not editable here.
        trailingContent = {
            FeedbackSwitch(
                checked = true,
                onCheckedChange = null,
                enabled = false,
                colors = SwitchDefaults.colors(
                    disabledCheckedThumbColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    disabledCheckedTrackColor = MaterialTheme.colorScheme.outlineVariant,
                ),
            )
        },
    )
}

@Composable
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
private fun DiagnosticLsposedRow(
    state: FeedbackDiagnosticPreparationPresentation.State,
    presentation: FeedbackDiagnosticPreparationPresentation,
) {
    SegmentedListItem(
        onClick = rememberClickAction(presentation::refreshLsposedAvailability),
        shapes = dpisSegmentedShapes(2, 3),
        colors = segmentedRowColors(),
        verticalAlignment = Alignment.CenterVertically,
        leadingContent = { Icon(painterResource(R.drawable.ic_healing_24), null) },
        content = { Text(stringResource(R.string.feedback_diagnostic_lsposed_status)) },
        supportingContent = { Text(state.lsposedStatus) },
        trailingContent = {
            Box(
                modifier = Modifier
                    .width(48.dp)
                    .fillMaxHeight(),
                contentAlignment = Alignment.Center,
            ) {
                FeedbackIconButton(
                    onClick = presentation::explainLsposedAvailability,
                ) {
                    Icon(
                        painter = painterResource(
                            if (state.lsposedAvailabilityCode == LSPOSED_AVAILABLE) {
                                R.drawable.ic_done_all_24
                            } else {
                                R.drawable.ic_warning_24
                            }
                        ),
                        contentDescription = stringResource(
                            R.string.feedback_diagnostic_lsposed_info_action
                        ),
                    )
                }
            }
        },
    )
}

@Composable
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
private fun DiagnosticSessionSection(
    state: FeedbackDiagnosticPreparationPresentation.State,
    presentation: FeedbackDiagnosticPreparationPresentation,
) {
    val locked = !state.startEnabled || state.phase == DiagnosticPhase.CAPTURING ||
        state.phase == DiagnosticPhase.FINISHING || state.phase == DiagnosticPhase.PACKAGING
    val rowModifier = Modifier.alpha(if (locked) 0.5f else 1f)
    val durationItemCount = if (state.durationEnabled) 4 else 3
    DiagnosticSection(R.string.feedback_diagnostic_duration_section) {
        SegmentedListItem(
            onClick = rememberClickAction {
                if (!locked) presentation.setRestartAppEnabled(!state.restartAppEnabled)
            },
            modifier = rowModifier,
            shapes = dpisSegmentedShapes(0, durationItemCount),
            colors = segmentedRowColors(),
            verticalAlignment = Alignment.CenterVertically,
            leadingContent = { Icon(painterResource(R.drawable.ic_wear_restart_alt_24), null) },
            content = { Text(stringResource(R.string.feedback_diagnostic_restart_app_title)) },
            supportingContent = { Text(stringResource(R.string.feedback_diagnostic_restart_app_hint)) },
            trailingContent = {
                FeedbackSwitch(
                    checked = state.restartAppEnabled,
                    onCheckedChange = presentation::setRestartAppEnabled,
                    enabled = !locked,
                )
            },
        )
        SegmentedListItem(
            onClick = rememberClickAction {
                if (!locked) presentation.setBackToStopEnabled(!state.backToStopEnabled)
            },
            modifier = rowModifier,
            shapes = dpisSegmentedShapes(1, durationItemCount),
            colors = segmentedRowColors(),
            verticalAlignment = Alignment.CenterVertically,
            leadingContent = { Icon(painterResource(R.drawable.ic_arrow_back_24), null) },
            content = { Text(stringResource(R.string.feedback_diagnostic_back_to_stop_title)) },
            supportingContent = { Text(stringResource(R.string.feedback_diagnostic_back_to_stop_hint)) },
            trailingContent = {
                FeedbackSwitch(
                    checked = state.backToStopEnabled,
                    onCheckedChange = presentation::setBackToStopEnabled,
                    enabled = !locked,
                )
            },
        )
        SegmentedListItem(
            onClick = rememberClickAction {
                if (!locked) presentation.setDurationEnabled(!state.durationEnabled)
            },
            modifier = rowModifier,
            shapes = dpisSegmentedShapes(2, durationItemCount),
            colors = segmentedRowColors(),
            verticalAlignment = Alignment.CenterVertically,
            leadingContent = { Icon(painterResource(R.drawable.ic_hourglass_check_24), null) },
            content = { Text(stringResource(R.string.feedback_diagnostic_duration_toggle_title)) },
            supportingContent = { Text(stringResource(R.string.feedback_diagnostic_duration_toggle_hint)) },
            trailingContent = {
                FeedbackSwitch(
                    checked = state.durationEnabled,
                    onCheckedChange = presentation::setDurationEnabled,
                    enabled = !locked,
                )
            },
        )
        AnimatedConditionalItem(visible = state.durationEnabled) {
            SegmentedListItem(
                onClick = {},
                modifier = rowModifier,
                shapes = dpisSegmentedShapes(3, durationItemCount),
                colors = segmentedRowColors(),
                content = {
                    DurationChipSelector(
                        selectedSeconds = state.durationSeconds,
                        onSelect = if (locked) ({}) else presentation::selectDuration,
                        enabled = !locked,
                    )
                },
            )
        }
    }
}

@Composable
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
private fun DiagnosticPerfettoSection(
    state: FeedbackDiagnosticPreparationPresentation.State,
    presentation: FeedbackDiagnosticPreparationPresentation,
) {
    val locked = !state.startEnabled || state.phase == DiagnosticPhase.CAPTURING ||
        state.phase == DiagnosticPhase.FINISHING || state.phase == DiagnosticPhase.PACKAGING
    DiagnosticSection(R.string.feedback_diagnostic_perfetto_section) {
        SegmentedListItem(
            onClick = rememberClickAction {
                if (!locked) presentation.setPerfettoEnabled(!state.perfettoEnabled)
            },
            modifier = Modifier.alpha(if (locked) 0.5f else 1f),
            shapes = dpisSegmentedShapes(0, 1),
            colors = segmentedRowColors(),
            verticalAlignment = Alignment.CenterVertically,
            leadingContent = { Icon(painterResource(R.drawable.ic_bug_report_24), null) },
            content = {
                Text(
                    stringResource(R.string.feedback_diagnostic_perfetto_toggle_title),
                    style = MaterialTheme.typography.titleMedium,
                )
            },
            supportingContent = {
                Text(
                    stringResource(R.string.feedback_diagnostic_perfetto_toggle_hint),
                    style = MaterialTheme.typography.bodyMedium,
                )
            },
            trailingContent = {
                FeedbackSwitch(
                    checked = state.perfettoEnabled,
                    onCheckedChange = presentation::setPerfettoEnabled,
                    enabled = !locked,
                )
            },
        )
    }
}

@Composable
private fun DurationChipSelector(
    selectedSeconds: Int,
    onSelect: (Int) -> Unit,
    enabled: Boolean,
) {
    var customDialogVisible by rememberSaveable { mutableStateOf(false) }
    val presets = listOf(
        10 to stringResource(R.string.feedback_diagnostic_duration_option, "10s"),
        30 to stringResource(R.string.feedback_diagnostic_duration_option, "30s"),
        60 to stringResource(R.string.feedback_diagnostic_duration_option, "1min"),
        300 to stringResource(R.string.feedback_diagnostic_duration_option, "5min"),
    )
    val customSelected = selectedSeconds !in presets.map { it.first }

    HorizontalScrollWithEdgeFade(
        owningSurfaceColor = MaterialTheme.colorScheme.surfaceBright,
        contentPadding = PaddingValues(horizontal = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
            FeedbackFilterChip(
                selected = customSelected,
                onClick = { if (enabled) customDialogVisible = true },
                enabled = enabled,
                label = {
                    Text(
                        if (customSelected) {
                            "${selectedSeconds}s"
                        } else {
                            stringResource(R.string.feedback_diagnostic_duration_custom)
                        },
                    )
                },
            )
            presets.forEach { (seconds, label) ->
                FeedbackFilterChip(
                    selected = selectedSeconds == seconds,
                    onClick = { if (enabled) onSelect(seconds) },
                    enabled = enabled,
                    label = { Text(label) },
                )
            }
    }

    if (customDialogVisible && enabled) {
        CustomDurationDialog(
            initialSeconds = if (customSelected) selectedSeconds else null,
            onDismiss = { customDialogVisible = false },
            onConfirm = {
                onSelect(it)
                customDialogVisible = false
            },
        )
    }
}

@Composable
private fun CustomDurationDialog(
    initialSeconds: Int?,
    onDismiss: () -> Unit,
    onConfirm: (Int) -> Unit,
) {
    var input by rememberSaveable(initialSeconds) {
        mutableStateOf(initialSeconds?.toString().orEmpty())
    }
    val seconds = input.toIntOrNull()
    val valid = seconds != null &&
        seconds in MIN_DIAGNOSTIC_DURATION_SECONDS..MAX_DIAGNOSTIC_DURATION_SECONDS

    val focusBoundary = rememberTextInputFocusBoundary()
    ModalDialog(
        onDismissRequest = onDismiss,
        imeFocusBoundary = focusBoundary,
    ) {
        DialogColumn(
            title = {
                DialogTitle(stringResource(R.string.feedback_diagnostic_duration_custom_title))
            },
            actions = {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FeedbackTextButton(onClick = onDismiss, modifier = Modifier.weight(1f)) {
                        Text(stringResource(R.string.feedback_diagnostic_duration_custom_cancel))
                    }
                    FeedbackTextButton(
                        onClick = { onConfirm(seconds!!) },
                        enabled = valid,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(stringResource(R.string.feedback_diagnostic_duration_custom_confirm))
                    }
                }
            },
        ) {
            OutlinedTextField(
                value = input,
                onValueChange = { value -> input = value.filter(Char::isDigit) },
                label = { Text(stringResource(R.string.feedback_diagnostic_duration_custom_label)) },
                supportingText = {
                    Text(
                        if (input.isNotEmpty() && !valid) {
                            stringResource(R.string.feedback_diagnostic_duration_custom_error)
                        } else {
                            stringResource(R.string.feedback_diagnostic_duration_custom_range)
                        },
                    )
                },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .reportTextInputFocusBounds(focusBoundary, "diagnostic-duration")
                    .textInputFocusBehavior(),
            )
        }
    }
}

@Composable
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
private fun DiagnosticPhaseSection(
    state: FeedbackDiagnosticPreparationPresentation.State,
    presentation: FeedbackDiagnosticPreparationPresentation,
) {
    DiagnosticSection(R.string.feedback_diagnostic_status_section) {
        when (state.phase) {
            DiagnosticPhase.PREPARING,
            DiagnosticPhase.IDLE,
            DiagnosticPhase.CANCELLED -> {
                // Keep the final-result card footprint present from first entry. Only this slot
                // changes state; the introduction and preparation controls never disappear.
                DiagnosticResultPlaceholder()
            }
            DiagnosticPhase.CAPTURING -> {
                SegmentedListItem(
                    onClick = {},
                    shapes = dpisSegmentedShapes(0, 1),
                    colors = segmentedRowColors(),
                    content = { Text(stringResource(R.string.feedback_diagnostic_recording_title)) },
                )
            }
            DiagnosticPhase.FINISHING,
            DiagnosticPhase.PACKAGING -> {
                SegmentedListItem(
                    onClick = {},
                    shapes = dpisSegmentedShapes(0, 1),
                    colors = segmentedRowColors(),
                    leadingContent = { Icon(painterResource(R.drawable.ic_overview_24), null) },
                    content = { Text(stringResource(R.string.feedback_diagnostic_packaging_message)) },
                    trailingContent = {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth(0.28f))
                    },
                )
            }
            DiagnosticPhase.FAILED -> {
                DiagnosticStatusRow(
                    R.drawable.ic_bug_report_24,
                    R.string.feedback_diagnostic_save_failed,
                    stringResource(R.string.feedback_diagnostic_save_failed),
                    0,
                    1,
                )
            }
            DiagnosticPhase.READY -> {
                DiagnosticOutputDetails(state, presentation)
            }
        }
    }
}

@Composable
private fun DiagnosticOutputDetails(
    state: FeedbackDiagnosticPreparationPresentation.State,
    presentation: FeedbackDiagnosticPreparationPresentation,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceBright,
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = stringResource(R.string.feedback_diagnostic_ready_message),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = state.packageFileName,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { presentation.copyPackagePath(state.packagePath) },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = state.packageMetadata,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            state.outputEntries.forEachIndexed { index, entry ->
                DiagnosticOutputFileCard(entry)
                if (index < state.outputEntries.lastIndex) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
            }
        }
    }
}

@Composable
private fun DiagnosticOutputFileCard(
    entry: FeedbackDiagnosticPreparationPresentation.OutputEntry,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painter = painterResource(diagnosticArtifactIcon(entry.fileName)),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp),
        )
        Text(
            text = entry.fileName,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 10.dp),
        )
        Text(
            text = entry.metadata,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.End,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(0.9f),
        )
    }
}

@Composable
private fun DiagnosticOutputFileBackdrop() {
    // The outer output card owns every readable detail. This inset remains a file-card visual
    // anchor only, so it never duplicates the surrounding file names or metadata.
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .height(72.dp),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceBright,
    ) {}
}

@Composable
private fun DiagnosticResultPlaceholder() {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceBright,
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.feedback_diagnostic_output_pending),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            DiagnosticOutputFileBackdrop()
        }
    }
}

@Composable
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
private fun DiagnosticStatusRow(
    iconRes: Int,
    titleRes: Int,
    value: String,
    index: Int,
    total: Int,
) {
    SegmentedListItem(
        onClick = {},
        shapes = dpisSegmentedShapes(index, total),
        colors = segmentedRowColors(),
        verticalAlignment = Alignment.CenterVertically,
        leadingContent = { Icon(painterResource(iconRes), null) },
        content = { Text(stringResource(titleRes)) },
        supportingContent = { Text(value) },
    )
}

