package io.github.kwensiu.dpis.shell

import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.kwensiu.dpis.applist.ui.shouldUseAppListTwoPane
import io.github.kwensiu.dpis.ui.MainUiState.WorkspaceMode
import io.github.kwensiu.dpis.ui.shouldShowAppEditorOverlay
import io.github.kwensiu.dpis.ui.workspace.WorkspaceHorizontalLayout
import io.github.kwensiu.dpis.ui.workspace.WorkspaceNavigationLayout
import io.github.kwensiu.dpis.ui.workspace.WorkspaceDrawerMinWindowWidth
import io.github.kwensiu.dpis.ui.workspace.WorkspaceDrawerWidth
import io.github.kwensiu.dpis.ui.workspace.WorkspaceRailMinWindowWidth
import io.github.kwensiu.dpis.ui.workspace.WorkspaceRailWidth
import io.github.kwensiu.dpis.ui.workspace.WorkspaceTwoPaneMinWidth
import io.github.kwensiu.dpis.ui.workspace.resolveWorkspaceNavigationLayout
import org.junit.Assert.assertEquals
import org.junit.Test

class DpisWorkspaceNavigationPolicyTest {
    @Test
    fun railBreakpointPreservesTwoPaneWorkspaceWidth() {
        assertEquals(
            WorkspaceTwoPaneMinWidth + WorkspaceRailWidth,
            WorkspaceRailMinWindowWidth
        )
        assertEquals(
            WorkspaceNavigationLayout.BOTTOM_BAR,
            resolveWorkspaceNavigationLayout(WorkspaceRailMinWindowWidth - 1.dp, 800.dp, false)
        )
        assertEquals(
            WorkspaceNavigationLayout.NAVIGATION_RAIL,
            resolveWorkspaceNavigationLayout(WorkspaceRailMinWindowWidth, 800.dp, false)
        )
    }

    @Test
    fun drawerBreakpointPreservesTwoPaneWorkspaceWidth() {
        assertEquals(
            WorkspaceTwoPaneMinWidth + WorkspaceDrawerWidth,
            WorkspaceDrawerMinWindowWidth
        )
        assertEquals(
            WorkspaceNavigationLayout.NAVIGATION_RAIL,
            resolveWorkspaceNavigationLayout(WorkspaceDrawerMinWindowWidth - 1.dp, 800.dp, false)
        )
        assertEquals(
            WorkspaceNavigationLayout.NAVIGATION_DRAWER,
            resolveWorkspaceNavigationLayout(WorkspaceDrawerMinWindowWidth, 800.dp, false)
        )
    }

    @Test
    fun narrowLandscapeWindowKeepsNavigationRail() {
        assertEquals(
            WorkspaceNavigationLayout.NAVIGATION_RAIL,
            resolveWorkspaceNavigationLayout(500.dp, 300.dp, false)
        )
    }

    @Test
    fun portraitWindowStillUsesBottomBarBelowRailBreakpoint() {
        assertEquals(
            WorkspaceNavigationLayout.BOTTOM_BAR,
            resolveWorkspaceNavigationLayout(500.dp, 800.dp, false)
        )
    }

    @Test
    fun sideNavigationBreakpointsReserveOnlyInsetsOutsideTheNavigationSurface() {
        assertEquals(
            WorkspaceNavigationLayout.BOTTOM_BAR,
            resolveWorkspaceNavigationLayout(703.dp, 900.dp, false, 8.dp, 16.dp),
        )
        assertEquals(
            WorkspaceNavigationLayout.NAVIGATION_RAIL,
            resolveWorkspaceNavigationLayout(704.dp, 900.dp, false, 8.dp, 16.dp),
        )
        assertEquals(
            WorkspaceNavigationLayout.NAVIGATION_RAIL,
            resolveWorkspaceNavigationLayout(863.dp, 300.dp, false, 24.dp, 24.dp),
        )
        assertEquals(
            WorkspaceNavigationLayout.NAVIGATION_DRAWER,
            resolveWorkspaceNavigationLayout(864.dp, 300.dp, false, 24.dp, 24.dp),
        )
    }

    @Test
    fun bottomBarLeavesBothHorizontalInsetsForWorkspaceContent() {
        val layout = WorkspaceHorizontalLayout(WorkspaceNavigationLayout.BOTTOM_BAR, 12.dp, 24.dp)
        assertEquals(12.dp, layout.contentStart)
        assertEquals(24.dp, layout.contentEnd)
        assertEquals(464.dp, layout.contentWidth(1000, Density(2f)))
    }

    @Test
    fun appEditorAccountsForSideNavigationAndCutoutsInLandscape() = with(Density(2.5f)) {
        fun showsOverlay(windowWidth: Dp, start: Dp = 0.dp, end: Dp = 0.dp): Boolean {
            val navigation = resolveWorkspaceNavigationLayout(windowWidth, 300.dp, false, start, end)
            val layout = WorkspaceHorizontalLayout(navigation, start, end)
            val contentWidth = layout.contentWidth(windowWidth.roundToPx(), this)
            return shouldShowAppEditorOverlay(WorkspaceMode.APP, true, contentWidth)
        }

        assertEquals(true, showsOverlay(620.dp))
        assertEquals(true, showsOverlay(640.dp))
        assertEquals(true, showsOverlay(679.dp))
        assertEquals(false, showsOverlay(680.dp))
        assertEquals(true, showsOverlay(680.dp, start = 24.dp))
        assertEquals(true, showsOverlay(680.dp, end = 24.dp))
        assertEquals(false, showsOverlay(704.dp, start = 24.dp))
        assertEquals(false, showsOverlay(704.dp, end = 24.dp))
        assertEquals(true, showsOverlay(704.dp, start = 12.dp, end = 24.dp))
        assertEquals(false, showsOverlay(840.dp, start = 24.dp))
        assertEquals(false, showsOverlay(864.dp, start = 24.dp, end = 24.dp))
    }

    @Test
    fun overlayYieldsToDetailAtTheSamePixelAsTheList() = with(Density(2.96875f)) {
        // At 475 dpi the rail measures 238 px, not 237.5. The end inset takes another 71 px.
        val layout = WorkspaceHorizontalLayout(WorkspaceNavigationLayout.NAVIGATION_RAIL, 0.dp, 71.toDp())
        for (windowPx in 2090..2091) {
            val listWidth = (windowPx - 238 - 71).toDp()
            val contentWidth = layout.contentWidth(windowPx, this)
            assertEquals(
                !shouldUseAppListTwoPane(true, listWidth),
                shouldShowAppEditorOverlay(WorkspaceMode.APP, true, contentWidth),
            )
        }
    }

    @Test
    fun portraitEditorOverlayIsLimitedToTheAppWorkspace() {
        assertEquals(true, shouldShowAppEditorOverlay(WorkspaceMode.APP, false, 800.dp))
        assertEquals(false, shouldShowAppEditorOverlay(WorkspaceMode.TEMPLATE, false, 800.dp))
    }

    @Test
    fun appListKeepsOverlayForNarrowLandscape() {
        assertEquals(false, shouldUseAppListTwoPane(true, 599.dp))
        assertEquals(true, shouldUseAppListTwoPane(true, WorkspaceTwoPaneMinWidth))
        assertEquals(false, shouldUseAppListTwoPane(false, 800.dp))
    }

    @Test
    fun fractionalDensityUsesTheSameRemainingPixelsAsTheMeasuredList() {
        val density = Density(2.332f)
        val layout = WorkspaceHorizontalLayout(WorkspaceNavigationLayout.NAVIGATION_RAIL, 0.dp, 0.dp)
        // At this density the rail rounds to 187 px and the list needs at least 1400 px.
        assertEquals(false, shouldUseAppListTwoPane(true, layout.contentWidth(1586, density)))
        assertEquals(true, shouldUseAppListTwoPane(true, layout.contentWidth(1587, density)))
    }
}
