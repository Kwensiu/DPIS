package io.github.kwensiu.dpis.diagnostics.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.dp
import io.github.kwensiu.dpis.R
import io.github.kwensiu.dpis.diagnostics.DiagnosticPhase
import io.github.kwensiu.dpis.ui.design.ComposeDesignSystem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class FeedbackDiagnosticComposeTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun watchWidthShowsAllThreeActionsWhenPackagingFinishesAfterScrolling() {
        val actions = mutableListOf<String>()
        val page = preparation(actions)
        page.markPackaging()
        composeRule.setContent {
            ComposeDesignSystem(darkTheme = true, dynamicColor = false) {
                Box(Modifier.size(200.dp)) { FeedbackDiagnosticPreparationContent(page) }
            }
        }

        val setting = composeRule.activity.getString(R.string.feedback_diagnostic_perfetto_toggle_title)
        composeRule.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(setting))
        composeRule.runOnIdle { page.showReady("example.zip", "24 KB", emptyList()) }
        composeRule.onNodeWithContentDescription(composeRule.activity.getString(R.string.feedback_diagnostic_save_action))
            .assertIsDisplayed().performClick()
        composeRule.onNodeWithContentDescription(composeRule.activity.getString(R.string.feedback_diagnostic_share_action))
            .assertIsDisplayed().performClick()
        composeRule.onNodeWithText(composeRule.activity.getString(R.string.feedback_diagnostic_record_again))
            .assertIsDisplayed().assertWidthIsAtLeast(140.dp).performClick()
        composeRule.runOnIdle { assertEquals(listOf("save", "share", "start"), actions) }
    }

    @Test
    fun sessionRowsExposeTheirDisabledStateFromStartupThroughPackaging() {
        val page = preparation(mutableListOf())
        composeRule.setContent {
            ComposeDesignSystem(darkTheme = false, dynamicColor = false) {
                FeedbackDiagnosticPreparationContent(page)
            }
        }
        fun checkRows(enabled: Boolean) {
            for (id in listOf(
                R.string.feedback_diagnostic_restart_app_title,
                R.string.feedback_diagnostic_back_to_stop_title,
                R.string.feedback_diagnostic_duration_toggle_title,
                R.string.feedback_diagnostic_perfetto_toggle_title,
            )) {
                val label = composeRule.activity.getString(id)
                composeRule.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(label))
                val row = composeRule.onNodeWithText(label)
                if (enabled) row.assertIsEnabled() else row.assertIsNotEnabled()
            }
        }
        checkRows(true)
        composeRule.runOnIdle { page.start() }
        checkRows(false)
        composeRule.runOnIdle {
            page.setStartEnabled(true)
            page.markRecording()
        }
        checkRows(false)
        composeRule.runOnIdle { page.markStopping() }
        checkRows(false)
        composeRule.runOnIdle { page.markPackaging() }
        checkRows(false)
        composeRule.runOnIdle { page.showReady("example.zip", "24 KB", emptyList()) }
        checkRows(true)
    }

    private fun preparation(actions: MutableList<String>) = FeedbackDiagnosticPreparationPresentation(
        initialState = FeedbackDiagnosticPreparationPresentation.State(
            appLabel = "Example",
            packageName = "com.example.app",
            appIcon = null,
            versionName = "1.0",
            rootStatus = "",
            logStatus = "",
            lsposedStatus = "",
            lsposedAvailabilityCode = 0,
            lsposedExplanation = "",
            startEnabled = true,
            phase = DiagnosticPhase.PREPARING,
        ),
        onBack = {},
        onStart = { actions.add("start") },
        onStop = { true },
        onSave = { actions.add("save") },
        onShare = { actions.add("share") },
        onRefreshRootPermission = {},
        onRefreshLsposedAvailability = {},
        onExplainLsposedUnavailable = {},
        onCopyPackagePath = {},
        onRestartAppChanged = {},
        onBackToStopChanged = {},
        onDurationEnabledChanged = {},
        onDurationSecondsChanged = {},
        onOpenCacheManagement = {},
    )

    @Test
    fun darkResultContentShowsFilesAndDispatchesBothActions() {
        var saved = false
        var shared = false
        composeRule.setContent {
            ComposeDesignSystem(darkTheme = true, dynamicColor = false) {
                FeedbackDiagnosticResultContent(
                    title = "Diagnostic ready",
                    packageLine = "Package: example.app",
                    versionLine = "Version: 1.0",
                    entries = listOf(
                        DiagnosticEntryUi("diagnostic.txt", "12 lines")
                    ),
                    onSave = { saved = true },
                    onShare = { shared = true }
                )
            }
        }

        composeRule.onNodeWithText("diagnostic.txt").assertIsDisplayed()
        composeRule.onNodeWithText(
            composeRule.activity.getString(R.string.feedback_diagnostic_save_action)
        ).performClick()
        composeRule.onNodeWithText(
            composeRule.activity.getString(R.string.feedback_diagnostic_share_action)
        ).performClick()
        composeRule.runOnIdle {
            assertTrue(saved)
            assertTrue(shared)
        }
    }
}
