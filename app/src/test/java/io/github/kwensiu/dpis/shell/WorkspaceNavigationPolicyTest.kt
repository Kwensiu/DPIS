package io.github.kwensiu.dpis.shell

import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import io.github.kwensiu.dpis.ui.workspace.WorkspaceNavigationLayout
import io.github.kwensiu.dpis.ui.workspace.WorkspaceDrawerMinWindowWidth
import io.github.kwensiu.dpis.ui.workspace.WorkspaceDrawerWidth
import io.github.kwensiu.dpis.ui.workspace.WorkspaceRailMinWindowWidth
import io.github.kwensiu.dpis.ui.workspace.WorkspaceRailWidth
import io.github.kwensiu.dpis.ui.workspace.WorkspaceTwoPaneMinWidth
import io.github.kwensiu.dpis.ui.workspace.resolveWorkspaceNavigationLayout
import io.github.kwensiu.dpis.ui.workspace.workspaceContentWidth
import io.github.kwensiu.dpis.applist.ui.shouldUseAppListTwoPane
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
    fun appListKeepsOverlayForNarrowLandscape() {
        assertEquals(false, shouldUseAppListTwoPane(true, 599.dp))
        assertEquals(true, shouldUseAppListTwoPane(true, WorkspaceTwoPaneMinWidth))
        assertEquals(false, shouldUseAppListTwoPane(false, 800.dp))
    }

    @Test
    fun landscapeEditorKeepsTheSheetUntilTheListHasRoomForBothPanes() {
        val density = Density(2f)
        fun usesDetail(width: Int, inset: Int = 0) = shouldUseAppListTwoPane(
            isLandscape = true,
            maxWidth = density.workspaceContentWidth(width.dp, 360.dp, inset.dp),
        )

        assertEquals(false, usesDetail(640))
        assertEquals(false, usesDetail(679))
        assertEquals(true, usesDetail(680))
        assertEquals(false, usesDetail(680, inset = 24))
        assertEquals(true, usesDetail(704, inset = 24))
        // The drawer includes its own inset within its fixed width.
        assertEquals(true, usesDetail(840, inset = 24))
    }

    @Test
    fun fractionalDensityUsesTheSameRemainingPixelsAsTheMeasuredList() {
        val density = Density(2.332f)
        // At this density the rail rounds to 187 px and the list needs at least 1400 px.
        with(density) {
            val narrow = workspaceContentWidth(1586.toDp(), 360.dp, 0.dp)
            val wide = workspaceContentWidth(1587.toDp(), 360.dp, 0.dp)
            assertEquals(false, shouldUseAppListTwoPane(true, narrow))
            assertEquals(true, shouldUseAppListTwoPane(true, wide))
        }
    }
}
