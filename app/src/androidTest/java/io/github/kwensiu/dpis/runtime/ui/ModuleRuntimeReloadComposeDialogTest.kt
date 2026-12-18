package io.github.kwensiu.dpis.runtime.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import io.github.kwensiu.dpis.R
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import io.github.kwensiu.dpis.ui.design.ComposeDesignSystem

class ModuleRuntimeReloadComposeDialogTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun runtimeNoticeAcknowledgesFromSingleAction() {
        var acknowledged = false
        composeRule.setContent {
            ComposeDesignSystem(darkTheme = false, dynamicColor = false) {
                RuntimeReloadNoticeContent { acknowledged = true }
            }
        }
        composeRule.onNodeWithText(
            composeRule.activity.getString(R.string.module_runtime_reload_ack_button)).performClick()
        assertTrue(acknowledged)
    }
}