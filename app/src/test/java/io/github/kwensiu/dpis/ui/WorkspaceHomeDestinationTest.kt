package io.github.kwensiu.dpis.ui

import io.github.kwensiu.dpis.settings.PageSettingsStore
import io.github.kwensiu.dpis.ui.workspace.WorkspaceDestination
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WorkspaceHomeDestinationTest {
    @Test
    fun usesTheConfiguredStartupPageWhenItIsVisible() {
        assertEquals(
            WorkspaceDestination.SETTINGS,
            workspaceHomeDestination(
                "SETTINGS",
                listOf(WorkspaceDestination.APP, WorkspaceDestination.SETTINGS),
            ),
        )
        assertEquals(
            WorkspaceDestination.HOME,
            workspaceHomeDestination(
                PageSettingsStore.HOME,
                listOf(
                    WorkspaceDestination.APP,
                    WorkspaceDestination.HOME,
                    WorkspaceDestination.SETTINGS,
                ),
            ),
        )
    }

    @Test
    fun fallsBackToHomeWhenTheStartupPageIsHidden() {
        assertEquals(
            WorkspaceDestination.HOME,
            workspaceHomeDestination(
                "APP",
                listOf(WorkspaceDestination.HOME, WorkspaceDestination.SETTINGS),
            ),
        )
    }

    @Test
    fun fallsBackToTheFirstVisibleTabWhenHomeIsAlsoHidden() {
        assertEquals(
            WorkspaceDestination.SETTINGS,
            workspaceHomeDestination(
                "APP",
                listOf(WorkspaceDestination.SETTINGS),
            ),
        )
    }

    @Test
    fun returnsNullWhenNothingIsVisible() {
        assertNull(workspaceHomeDestination(PageSettingsStore.HOME, emptyList()))
    }
}
