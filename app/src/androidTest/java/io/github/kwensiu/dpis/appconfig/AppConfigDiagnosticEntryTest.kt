package io.github.kwensiu.dpis.appconfig

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.kwensiu.dpis.R
import io.github.kwensiu.dpis.appconfig.editor.EditorActions
import io.github.kwensiu.dpis.appconfig.editor.EditorDraft
import io.github.kwensiu.dpis.appconfig.editor.EditorPresentation
import io.github.kwensiu.dpis.appconfig.editor.EditorPresentationFactory
import io.github.kwensiu.dpis.applist.AppListItem
import io.github.kwensiu.dpis.applist.ui.AppCatalogDetailPane
import io.github.kwensiu.dpis.quickconfig.ui.QuickConfigContent
import io.github.kwensiu.dpis.quickconfig.ui.QuickConfigPresentation
import io.github.kwensiu.dpis.ui.ConfigEditorDestination
import io.github.kwensiu.dpis.ui.MainUiState
import io.github.kwensiu.dpis.ui.MainWorkspacePresentationCoordinator
import io.github.kwensiu.dpis.ui.design.ComposeDesignSystem
import io.github.kwensiu.dpis.viewport.ViewportApplyMode
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AppConfigDiagnosticEntryTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val item = AppListItem(
        "Example", "com.example.target", false, false, null, ViewportApplyMode.AUTO,
        null, null, true, false, false, null,
    )
    private val draft = EditorDraft.fromItem(item)
    private val requests = mutableListOf<EditorDraft>()
    private val label get() = compose.activity.getString(R.string.feedback_diagnostic_action)

    @Test
    fun quickConfigKeepsSaveAndProcessActionsWithoutOfferingDiagnostics() {
        val edited = draft.withFontInput("125")
        val actions = EditorActions.create(host, edited)
        fun quickEditor(destination: ConfigEditorDestination) = EditorPresentationFactory.create(
            item, "1.0", edited, "", "", draft, false, true, emptySet(), destination, actions,
        )
        val presentation = QuickConfigPresentation().apply { show(quickEditor(ConfigEditorDestination.MAIN)) }
        compose.setContent {
            ComposeDesignSystem(darkTheme = false) {
                QuickConfigContent(presentation) { error("Unexpected dismissal") }
            }
        }

        compose.onNodeWithContentDescription(label).assertDoesNotExist()
        compose.onNodeWithText(compose.activity.getString(R.string.sheet_unsaved_badge)).assertIsDisplayed()
        compose.onNodeWithText(compose.activity.getString(R.string.status_save_button)).assertHasClickAction()
        compose.onNodeWithText(compose.activity.getString(R.string.dialog_restart_button)).assertHasClickAction()
        compose.runOnIdle { presentation.show(quickEditor(ConfigEditorDestination.HOOK_CHAIN_INTERFACE)) }
        compose.onNodeWithContentDescription(label).assertDoesNotExist()
    }

    @Test
    fun detailPaneOffersOneDiagnosticActionOnlyForTheSelectedAppMainPage() {
        val selected = mutableStateOf<EditorPresentation.State?>(null)
        compose.setContent {
            ComposeDesignSystem(darkTheme = false) {
                AppCatalogDetailPane({ selected.value }, topSafePadding = 0.dp, bottomPadding = 0.dp)
            }
        }

        compose.onNodeWithContentDescription(label).assertDoesNotExist()
        compose.runOnIdle { selected.value = editor() }
        clickOnlyDiagnosticAction()
        compose.runOnIdle { selected.value = editor(ConfigEditorDestination.HOOK_CHAIN_FONT) }
        compose.onNodeWithContentDescription(label).assertDoesNotExist()
    }

    @Test
    fun singlePaneSheetDoesNotDuplicateTheTopButtonOrShowItOnChildPages() {
        val selected = mutableStateOf(editor())
        val workspace = MainWorkspacePresentationCoordinator(
            object : MainWorkspacePresentationCoordinator.Content {
                override fun appEditorState() = selected.value
                override fun appState() = error("Unexpected catalog")
                override fun homeState() = error("Unexpected home")
                override fun toolsState() = null
                override fun changeToolsPending(percent: Int) = error("Unexpected tools")
                override fun applyTools() = error("Unexpected tools")
                override fun restoreTools() = error("Unexpected tools")
                override fun requestToolsPermission() = error("Unexpected tools")
                override fun settings() = error("Unexpected settings")
                override fun templateWorkspace() = error("Unexpected templates")
            },
        )
        compose.setContent {
            ComposeDesignSystem(darkTheme = false) {
                val contentWidth = 360.dp
                Box(Modifier.width(contentWidth)) {
                    workspace.RenderAppEditorOverlay(MainUiState.WorkspaceMode.APP, contentWidth)
                }
            }
        }

        clickOnlyDiagnosticAction()
        compose.runOnIdle { selected.value = editor(ConfigEditorDestination.HOOK_CHAIN_INTERFACE) }
        compose.onNodeWithContentDescription(label).assertDoesNotExist()
    }

    private fun clickOnlyDiagnosticAction() {
        compose.onAllNodesWithContentDescription(label).assertCountEquals(1)
        compose.onNodeWithContentDescription(label).assertIsDisplayed().assertHasClickAction().performClick()
        compose.runOnIdle { assertEquals(listOf(draft), requests) }
    }

    private fun editor(destination: ConfigEditorDestination = ConfigEditorDestination.MAIN) =
        EditorPresentationFactory.create(
            item, "1.0", draft, "", "", draft, false, true, emptySet(), destination,
            EditorActions.create(host, draft) { requests.add(draft) },
        )

    private val host = object : EditorActions.Host {
        override fun updateDraft(draft: EditorDraft) = error("Unexpected edit")
        override fun resetDraft() = error("Unexpected reset")
        override fun showWechatDpiHelp() = error("Unexpected help")
        override fun navigate(destination: ConfigEditorDestination) = error("Unexpected navigation")
        override fun toggleScope(currentlySelected: Boolean, onSelected: Runnable, onDeselected: Runnable) =
            error("Unexpected scope change")
        override fun setDpisEnabled(enabled: Boolean) = error("Unexpected toggle")
        override fun executeProcessAction(action: AppConfigProcessAction) = error("Unexpected process action")
        override fun save(draft: EditorDraft) = error("Unexpected save")
        override fun close() = error("Unexpected close")
    }
}
