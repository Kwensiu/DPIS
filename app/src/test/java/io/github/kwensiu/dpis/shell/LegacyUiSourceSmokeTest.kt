package io.github.kwensiu.dpis.shell

import io.github.kwensiu.dpis.SourceSmokeTestPaths

import io.github.kwensiu.dpis.applist.ui.StatusFormatter
import io.github.kwensiu.dpis.fonts.runtime.FontApplyMode
import io.github.kwensiu.dpis.viewport.ViewportApplyMode
import io.github.kwensiu.dpis.viewport.ViewportTargetSpec
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LegacyUiSourceSmokeTest {
    @Test
    fun scopeUnavailableActionPromptsManualLsposedSelection() {
        val source = read("src/main/java/io/github/kwensiu/dpis/hooks/SystemScopeCoordinator.kt")
        val unavailableBlock = source.substringBefore("ScopeRequestGate.shared()")

        assertFalse(unavailableBlock.contains("openLsposedManager"))
        assertFalse(unavailableBlock.contains("scope_manual_manage_required"))
        assertFalse(unavailableBlock.contains("scope_manual_open_failed"))
        assertFalse(unavailableBlock.contains("R.string.status_save_requires_init"))
    }

    @Test
    fun unknownScopeHidesInjectionStatus() {
        val labels = StatusFormatter.Labels(
            "Injected", "Not injected", "Enabled", "Disabled", "Not enabled",
            "Not installed", "No value", "System", "Compat", "Interface", "Interface",
            "Font", "WeChat DPI", Locale.US,
        )
        val status = StatusFormatter.formatCompact(
            labels,
            StatusFormatter.StatusInput(
                false,
                false,
                ViewportTargetSpec.absoluteDp(320),
                ViewportApplyMode.COMPAT,
                null,
                FontApplyMode.OFF,
                null,
                true,
            ),
        )

        assertEquals("Interface 320dp", status)
    }

    @Test
    fun scopeActionIsEnabledOnlyWhenScopeIsKnown() {
        val editor = read("src/main/java/io/github/kwensiu/dpis/appconfig/ui/AppConfigEditorContent.kt")

        assertTrue(editor.contains("enabled = state.item.scopeKnown"))
    }

    private fun read(relativePath: String) = SourceSmokeTestPaths.read(relativePath)
}
