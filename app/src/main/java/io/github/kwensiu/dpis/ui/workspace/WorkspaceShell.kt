package io.github.kwensiu.dpis.ui.workspace

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.PermanentDrawerSheet
import androidx.compose.material3.PermanentNavigationDrawer
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.SurfaceTransformation
import androidx.wear.compose.material3.lazy.rememberTransformationSpec
import androidx.wear.compose.material3.lazy.transformedHeight
import io.github.kwensiu.dpis.R
import io.github.kwensiu.dpis.ui.design.LocalSpacing
import io.github.kwensiu.dpis.ui.design.rememberClickAction
import androidx.wear.compose.material3.Button as WearButton
import androidx.wear.compose.material3.ButtonDefaults as WearButtonDefaults
import androidx.wear.compose.material3.CompactButton as WearCompactButton
import androidx.wear.compose.material3.CompactButtonDefaults as WearCompactButtonDefaults
import androidx.wear.compose.material3.Icon as WearIcon
import androidx.wear.compose.material3.MaterialTheme as WearMaterialTheme
import androidx.wear.compose.material3.Text as WearText

/** Mirrors MainUiState.WorkspaceMode without introducing a second mutable selection state. */
enum class WorkspaceDestination(
    @param:StringRes val labelRes: Int,
    @param:DrawableRes val iconRes: Int,
    val testTag: String,
) {
    // Keep this sequence aligned with the established workspace navigation order.
    APP(R.string.workspace_app, R.drawable.ic_apps_24, "workspace-nav-app"),
    TEMPLATE(R.string.workspace_template, R.drawable.ic_template_24, "workspace-nav-template"),
    HOME(R.string.workspace_home, R.drawable.ic_home_24, "workspace-nav-home"),
    TOOLS(R.string.workspace_tools, R.drawable.ic_build_24, "workspace-nav-tools"),
    SETTINGS(R.string.workspace_settings, R.drawable.ic_settings_24, "workspace-nav-settings")
}

enum class WorkspaceNavigationLayout {
    COMPACT_RADIAL,
    BOTTOM_BAR,
    NAVIGATION_RAIL,
    NAVIGATION_DRAWER
}

// Side navigation is allowed only when its explicit width leaves enough room for the shared
// App/Template list-detail contract. Keeping these equations centralized prevents shell navigation
// changes from silently forcing either workspace back into its compact Sheet presentation.
internal val WorkspaceTwoPaneMinWidth = 600.dp
internal val WorkspaceRailWidth = 80.dp
internal val WorkspaceDrawerWidth = 240.dp
internal val WorkspaceRailMinWindowWidth = WorkspaceTwoPaneMinWidth + WorkspaceRailWidth
internal val WorkspaceDrawerMinWindowWidth = WorkspaceTwoPaneMinWidth + WorkspaceDrawerWidth

/** Compact Wear navigation is the single owner of space reserved for its floating selector. */
internal val LocalWearWorkspaceContentPadding = compositionLocalOf { PaddingValues() }

/** Pure policy so adaptive navigation remains independently testable. */
fun resolveWorkspaceNavigationLayout(
    maxWidth: Dp,
    maxHeight: Dp,
    isCompactUi: Boolean,
    startInset: Dp = 0.dp,
    endInset: Dp = 0.dp,
): WorkspaceNavigationLayout = when {
    // WatchUiMode owns classification. Its compact decision must win over width.
    isCompactUi -> WorkspaceNavigationLayout.COMPACT_RADIAL
    // The drawer contains its start inset; the rail reserves it outside the icon slot.
    maxWidth >= WorkspaceDrawerMinWindowWidth + endInset -> WorkspaceNavigationLayout.NAVIGATION_DRAWER
    // Narrow landscape keeps the rail even when the remaining width only fits a single pane.
    maxWidth > maxHeight || maxWidth >= WorkspaceRailMinWindowWidth + startInset + endInset ->
        WorkspaceNavigationLayout.NAVIGATION_RAIL
    else -> WorkspaceNavigationLayout.BOTTOM_BAR
}

internal class WorkspaceHorizontalLayout(
    navigation: WorkspaceNavigationLayout,
    startInset: Dp,
    endInset: Dp,
) {
    val sideNavigationWidth = when (navigation) {
        WorkspaceNavigationLayout.NAVIGATION_RAIL -> WorkspaceRailWidth + startInset
        WorkspaceNavigationLayout.NAVIGATION_DRAWER -> WorkspaceDrawerWidth
        WorkspaceNavigationLayout.BOTTOM_BAR, WorkspaceNavigationLayout.COMPACT_RADIAL -> 0.dp
    }
    val contentStart = if (navigation == WorkspaceNavigationLayout.BOTTOM_BAR) startInset else 0.dp
    val contentEnd = if (navigation == WorkspaceNavigationLayout.COMPACT_RADIAL) 0.dp else endInset

    // Match the separate pixel rounding of the navigation surface and each padding edge.
    fun contentWidth(windowWidthPx: Int, density: Density): Dp = with(density) {
        val available = windowWidthPx - sideNavigationWidth.roundToPx() -
            contentStart.roundToPx() - contentEnd.roundToPx()
        available.coerceAtLeast(0).toDp()
    }
}

/**
 * A stateless Compose shell for the five existing DPIS workspaces.
 *
 * [selectedDestination] and [onDestinationSelected] are supplied by the main
 * UI-state boundary. This keeps MainViewModel/MainUiAction authoritative while
 * each later migration can replace only its workspace content.
 * [overlay] covers both content and navigation, and receives the remaining content width
 * for adaptive presentation decisions without shrinking its own viewport.
 */
@Composable
fun WorkspaceShell(
    selectedDestination: WorkspaceDestination,
    onDestinationSelected: (WorkspaceDestination) -> Unit,
    isCompactUi: Boolean,
    modifier: Modifier = Modifier,
    showCompactNavigation: Boolean = true,
    destinations: List<WorkspaceDestination> = WorkspaceDestination.entries,
    overlay: (@Composable (contentWidth: Dp) -> Unit)? = null,
    content: @Composable (PaddingValues) -> Unit
) {
    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .semantics { testTagsAsResourceId = true },
    ) {
        // Persistent navigation uses the brightest neutral surface role so it remains
        // visually distinct from the page container without introducing an accent color.
        val navigationContainerColor = MaterialTheme.colorScheme.surfaceBright
        val horizontalInsets = pageHorizontalSafeInsets()
        val safePadding = horizontalInsets.asPaddingValues()
        val direction = LocalLayoutDirection.current
        val startInset = safePadding.calculateStartPadding(direction)
        val endInset = safePadding.calculateEndPadding(direction)
        val navigationLayout = resolveWorkspaceNavigationLayout(
            maxWidth, maxHeight, isCompactUi, startInset, endInset,
        )
        val horizontal = WorkspaceHorizontalLayout(navigationLayout, startInset, endInset)
        val workspaceContent: @Composable (Dp) -> Unit = { bottom ->
            Box(
                Modifier
                    .fillMaxSize()
                    .padding(start = horizontal.contentStart, end = horizontal.contentEnd)
                    .consumeWindowInsets(horizontalInsets),
            ) {
                content(PaddingValues(bottom = bottom))
            }
        }
        when (navigationLayout) {
            WorkspaceNavigationLayout.COMPACT_RADIAL -> CompactWearWorkspaceNavigation(
                selectedDestination = selectedDestination,
                onDestinationSelected = onDestinationSelected,
                showNavigation = showCompactNavigation,
                destinations = destinations,
                content = content
            )

            WorkspaceNavigationLayout.BOTTOM_BAR -> Scaffold(
                bottomBar = {
                    // Include horizontal display-cutout insets so the bar's colored surface
                    // reaches the camera-safe edge in landscape instead of being clipped.
                    NavigationBar(
                        containerColor = navigationContainerColor,
                        windowInsets = bottomNavigationSurfaceInsets()
                    ) {
                            destinations.forEach { destination ->
                                val label = stringResource(destination.labelRes)
                                val onDestinationClick = rememberClickAction {
                                    if (destination != selectedDestination) {
                                        onDestinationSelected(destination)
                                    }
                                }
                                NavigationBarItem(
                                    selected = destination == selectedDestination,
                                    onClick = onDestinationClick,
                                    modifier = Modifier.testTag(destination.testTag),
                                    icon = {
                                        Icon(
                                            painter = painterResource(destination.iconRes),
                                            contentDescription = label
                                        )
                                    },
                                    label = { Text(label) },
                                    // Match the established bottom-navigation density: only
                                    // the active destination exposes its text label.
                                    alwaysShowLabel = false
                                )
                            }
                    }
                },
                contentWindowInsets = WindowInsets(0, 0, 0, 0),
                content = { scaffoldPadding ->
                    workspaceContent(scaffoldPadding.calculateBottomPadding())
                }
            )

            WorkspaceNavigationLayout.NAVIGATION_RAIL -> {
                Row(Modifier.fillMaxSize()) {
                    // Keep the cutout outside the rail's fixed content width. Applying it as
                    // NavigationRail windowInsets shrinks the icon slot and clips the camera-side
                    // navigation icons on landscape devices.
                    Box(
                        modifier = Modifier
                            .width(horizontal.sideNavigationWidth)
                            .fillMaxHeight()
                            .background(navigationContainerColor)
                    ) {
                        NavigationRail(
                            modifier = Modifier
                                .padding(start = startInset)
                                .width(WorkspaceRailWidth),
                            containerColor = Color.Transparent,
                            windowInsets = verticalNavigationSurfaceInsets()
                        ) {
                            Column(
                                Modifier
                                    .fillMaxHeight()
                                    .verticalScroll(rememberScrollState())
                            ) {
                                destinations.forEach { destination ->
                                    val label = stringResource(destination.labelRes)
                                    val onDestinationClick = rememberClickAction {
                                        if (destination != selectedDestination) {
                                            onDestinationSelected(destination)
                                        }
                                    }
                                    NavigationRailItem(
                                        selected = destination == selectedDestination,
                                        onClick = onDestinationClick,
                                        modifier = Modifier.testTag(destination.testTag),
                                        icon = {
                                            Icon(
                                                painter = painterResource(destination.iconRes),
                                                contentDescription = label
                                            )
                                        },
                                        label = { Text(label) }
                                    )
                                }
                            }
                        }
                    }
                    workspaceContent(workspaceBottomInset(selectedDestination))
                }
            }

            WorkspaceNavigationLayout.NAVIGATION_DRAWER -> PermanentNavigationDrawer(
                drawerContent = {
                    PermanentDrawerSheet(
                        modifier = Modifier.width(horizontal.sideNavigationWidth),
                        drawerContainerColor = navigationContainerColor,
                        windowInsets = navigationSurfaceInsets()
                    ) {
                        Column(
                            Modifier
                                .fillMaxHeight()
                                .verticalScroll(rememberScrollState())
                        ) {
                            Text(
                                text = stringResource(R.string.app_name),
                                modifier = Modifier.padding(LocalSpacing.current.lg),
                                style = MaterialTheme.typography.titleLarge
                            )
                            destinations.forEach { destination ->
                                val label = stringResource(destination.labelRes)
                                val onDestinationClick = rememberClickAction {
                                    if (destination != selectedDestination) {
                                        onDestinationSelected(destination)
                                    }
                                }
                                NavigationDrawerItem(
                                    selected = destination == selectedDestination,
                                    onClick = onDestinationClick,
                                    icon = {
                                        Icon(
                                            painter = painterResource(destination.iconRes),
                                            contentDescription = label
                                        )
                                    },
                                    label = { Text(label) },
                                    modifier = Modifier
                                        .padding(horizontal = LocalSpacing.current.sm)
                                        .testTag(destination.testTag)
                                )
                            }
                        }
                    }
                }
            ) {
                workspaceContent(workspaceBottomInset(selectedDestination))
            }
        }
        if (overlay != null) {
            overlay(horizontal.contentWidth(constraints.maxWidth, LocalDensity.current))
        }
    }
}

/** Dedicated Wear OS navigation surface; phone navigation components do not fit round screens. */
@Composable
private fun CompactWearWorkspaceNavigation(
    selectedDestination: WorkspaceDestination,
    onDestinationSelected: (WorkspaceDestination) -> Unit,
    showNavigation: Boolean,
    destinations: List<WorkspaceDestination>,
    content: @Composable (PaddingValues) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    BackHandler(enabled = expanded) { expanded = false }
    val phoneColors = MaterialTheme.colorScheme
    val wearColors = WearMaterialTheme.colorScheme.copy(
        primary = phoneColors.primary,
        primaryContainer = phoneColors.primaryContainer,
        onPrimary = phoneColors.onPrimary,
        onPrimaryContainer = phoneColors.onPrimaryContainer,
        secondary = phoneColors.secondary,
        secondaryContainer = phoneColors.secondaryContainer,
        onSecondary = phoneColors.onSecondary,
        onSecondaryContainer = phoneColors.onSecondaryContainer,
        tertiary = phoneColors.tertiary,
        tertiaryContainer = phoneColors.tertiaryContainer,
        onTertiary = phoneColors.onTertiary,
        onTertiaryContainer = phoneColors.onTertiaryContainer,
        surfaceContainerLow = phoneColors.surfaceContainerLow,
        surfaceContainer = phoneColors.surfaceContainer,
        surfaceContainerHigh = phoneColors.surfaceContainerHigh,
        onSurface = phoneColors.onSurface,
        onSurfaceVariant = phoneColors.onSurfaceVariant,
        outline = phoneColors.outline,
        outlineVariant = phoneColors.outlineVariant,
        background = phoneColors.background,
        onBackground = phoneColors.onBackground,
        error = phoneColors.error,
        errorContainer = phoneColors.errorContainer,
        onError = phoneColors.onError,
        onErrorContainer = phoneColors.onErrorContainer
    )

    WearMaterialTheme(colorScheme = wearColors) {
        AppScaffold(modifier = Modifier.background(wearColors.background)) {
            if (expanded) {
                val listState = rememberTransformingLazyColumnState()
                val transformationSpec = rememberTransformationSpec()
                ScreenScaffold(scrollState = listState) { contentPadding ->
                    TransformingLazyColumn(
                        state = listState,
                        contentPadding = contentPadding,
                        modifier = Modifier.fillMaxSize()
                    ) {
                        items(
                            count = destinations.size,
                            key = { index -> destinations[index].name }
                        ) { index ->
                            val destination = destinations[index]
                            val label = stringResource(destination.labelRes)
                            val select = rememberClickAction {
                                expanded = false
                                if (destination != selectedDestination) {
                                    onDestinationSelected(destination)
                                }
                            }
                            WearButton(
                                onClick = select,
                                label = { WearText(label) },
                                icon = {
                                    WearIcon(
                                        painter = painterResource(destination.iconRes),
                                        contentDescription = label,
                                        modifier = Modifier.size(WearButtonDefaults.IconSize)
                                    )
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .transformedHeight(this, transformationSpec)
                                    .minimumVerticalContentPadding(
                                        WearButtonDefaults.minimumVerticalListContentPadding
                                    )
                                    .testTag(destination.testTag),
                                transformation = SurfaceTransformation(transformationSpec)
                            )
                        }
                    }
                }
            } else {
                Box(Modifier.fillMaxSize()) {
                    content(
                        PaddingValues(
                            end = safeDrawingInsets().asPaddingValues()
                                .calculateEndPadding(LocalLayoutDirection.current),
                            bottom = workspaceBottomInset(selectedDestination),
                        ),
                    )
                    if (showNavigation) {
                        val openNavigation = rememberClickAction { expanded = true }
                        WearCompactButton(
                        onClick = openNavigation,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 28.dp)
                            .testTag("workspace-nav-menu"),
                        icon = {
                            WearIcon(
                                painter = painterResource(selectedDestination.iconRes),
                                contentDescription = stringResource(selectedDestination.labelRes),
                                modifier = Modifier.size(WearCompactButtonDefaults.ExtraSmallIconSize)
                            )
                        }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun safeDrawingInsets(): WindowInsets = pageSafeDrawingInsets()

/** The start-side rail owns only its own horizontal cutout and top status inset. */
@Composable
private fun navigationSurfaceInsets(): WindowInsets = safeDrawingInsets().only(
    WindowInsetsSides.Start + WindowInsetsSides.Top
)

/** Rail content keeps the top status inset but may render its final item under the gesture area. */
@Composable
private fun verticalNavigationSurfaceInsets(): WindowInsets = safeDrawingInsets().only(
    WindowInsetsSides.Top
)

/** Bottom navigation owns both the gesture boundary and horizontal camera cutouts. */
@Composable
private fun bottomNavigationSurfaceInsets(): WindowInsets = safeDrawingInsets().only(
    WindowInsetsSides.Start + WindowInsetsSides.End + WindowInsetsSides.Bottom
)

/** App and Template apply the gesture inset inside their scrollable content. */
@Composable
private fun workspaceBottomInset(destination: WorkspaceDestination): Dp = when (destination) {
    WorkspaceDestination.APP,
    WorkspaceDestination.TEMPLATE -> safeDrawingInsets().asPaddingValues().calculateBottomPadding()

    WorkspaceDestination.HOME,
    WorkspaceDestination.TOOLS,
    WorkspaceDestination.SETTINGS -> 0.dp
}
