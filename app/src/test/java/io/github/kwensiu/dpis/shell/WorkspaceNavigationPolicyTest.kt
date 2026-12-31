package io.github.kwensiu.dpis.shell

import androidx.compose.ui.unit.dp
import io.github.kwensiu.dpis.ui.workspace.WorkspaceNavigationLayout
import io.github.kwensiu.dpis.ui.workspace.WorkspaceDrawerMinWindowWidth
import io.github.kwensiu.dpis.ui.workspace.WorkspaceDrawerWidth
import io.github.kwensiu.dpis.ui.workspace.WorkspaceRailMinWindowWidth
import io.github.kwensiu.dpis.ui.workspace.WorkspaceRailWidth
import io.github.kwensiu.dpis.ui.workspace.WorkspaceTwoPaneMinWidth
import io.github.kwensiu.dpis.ui.workspace.resolveWorkspaceNavigationLayout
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
}
