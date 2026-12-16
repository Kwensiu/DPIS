package io.github.kwensiu.dpis.settings

import io.github.kwensiu.dpis.MainActivity
import io.github.kwensiu.dpis.R
import io.github.kwensiu.dpis.SourceSmokeTestPaths

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ModeHelpLayoutSmokeTest {
    @Test
    fun helpAndGuidePreserveNavigationAndAllGuideContentInCompose() {
        val helpSource = read("src/main/java/io/github/kwensiu/dpis/home/ModeHelpActivity.kt")
        val guideSource = read("src/main/java/io/github/kwensiu/dpis/home/ModeGuideActivity.kt")
        val activityContent = read("src/main/java/io/github/kwensiu/dpis/home/ui/ModeHelpContent.kt")
        val compose = read("src/main/java/io/github/kwensiu/dpis/home/ui/ModeHelpContent.kt")
        val cards = read("src/main/java/io/github/kwensiu/dpis/home/ui/ModeGuideContent.kt")
        val manifest = read("src/main/AndroidManifest.xml")
        val mainActivity = read("src/main/java/io/github/kwensiu/dpis/MainActivity.kt")
        val homeSession = read(
            "src/main/java/io/github/kwensiu/dpis/home/ui/HomeWorkspaceSession.kt"
        )

        assertTrue(helpSource.contains("installModeHelp()"))
        assertTrue(guideSource.contains("installModeGuide()"))
        assertTrue(activityContent.contains("Intent(this@installModeHelp, ModeGuideActivity::class.java)"))
        assertTrue(compose.contains("fun ModeHelpPage(onBack: () -> Unit, onOpenModeGuide: () -> Unit)"))
        assertTrue(cards.contains("fun ModeGuidePage(onBack: () -> Unit)"))
        assertTrue(compose.contains("ModeHelpPage") && cards.contains("ModeGuidePage"))
        assertTrue(compose.contains("Modifier.height(IntrinsicSize.Min)"))
        assertTrue(compose.contains(".fillMaxHeight()"))
        assertTrue(compose.contains("dpisClickable"))
        assertTrue(compose.contains("R.string.mode_help_tip_font_lag_question"))
        assertTrue(compose.contains("R.string.mode_help_tip_font_lag_steps"))
        assertTrue(compose.contains("R.string.mode_help_tip_font_lag_reason"))
        assertTrue(compose.contains("R.string.help_tutorial_system_summary") || cards.contains("R.string.help_tutorial_system_summary"))
        assertTrue(compose.contains("R.string.help_tutorial_compat_summary") || cards.contains("R.string.help_tutorial_compat_summary"))
        assertTrue(compose.contains("R.string.help_tutorial_scale_summary") || cards.contains("R.string.help_tutorial_scale_summary"))
        assertTrue(compose.contains("R.string.help_tutorial_width_summary") || cards.contains("R.string.help_tutorial_width_summary"))
        assertTrue(compose.contains("R.string.help_tutorial_font_hooks_summary") || cards.contains("R.string.help_tutorial_font_hooks_summary"))
        assertTrue(compose.contains("R.string.help_tutorial_typeface_summary") || cards.contains("R.string.help_tutorial_typeface_summary"))
        assertTrue(manifest.contains("android:name=\".home.ModeHelpActivity\""))
        assertTrue(manifest.contains("android:name=\".home.ModeGuideActivity\""))
        assertTrue(homeSession.contains("SecondaryDestination.ModeHelp"))
        assertFalse(mainActivity.contains("MainStandaloneRoute"))
    }

    private fun read(relativePath: String): String = SourceSmokeTestPaths.read(relativePath)
}
