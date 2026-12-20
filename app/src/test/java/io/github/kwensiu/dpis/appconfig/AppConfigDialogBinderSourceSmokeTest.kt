package io.github.kwensiu.dpis.appconfig

import io.github.kwensiu.dpis.SourceSmokeTestPaths

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppConfigDialogBinderSourceSmokeTest {
    @Test
    fun composeEditorOwnsTypefaceAndHookChainDestinations() {
        val process = read("src/main/java/io/github/kwensiu/dpis/appconfig/AppConfigEditor.kt")
        val gateway = read(
            "src/main/java/io/github/kwensiu/dpis/appconfig/ui/ComposeAppEditorActivityGateway.kt",
        )
        val content = read("src/main/java/io/github/kwensiu/dpis/appconfig/ui/AppConfigEditorContent.kt")
        val overlay = read("src/main/java/io/github/kwensiu/dpis/appconfig/ui/AppConfigEditorOverlay.kt")
        val typefacePage = read("src/main/java/io/github/kwensiu/dpis/fonts/ui/AppTypefacePickerPage.kt")
        val hookPage = read("src/main/java/io/github/kwensiu/dpis/fonts/ui/HookChainEditorPage.kt")
        val editorAnimation = read(
            "src/main/java/io/github/kwensiu/dpis/ui/editor/ConfigEditorAnimatedContent.kt",
        )
        val templates = read("src/main/java/io/github/kwensiu/dpis/templates/ui/TemplateWorkspaceContent.kt")

        assertTrue(process.contains("enum class AppConfigProcessAction"))
        assertFalse(process.contains("interface AppConfigEditorHost"))
        assertTrue(gateway.contains("private val showWechatDpiHelpAction: () -> Unit"))
        assertFalse(gateway.contains("io.github.kwensiu.dpis.quirks.ui"))
        assertTrue(gateway.contains("fun toggleScope("))
        assertTrue(gateway.contains("fun hookChainText("))
        assertFalse(gateway.contains("fun bind(dialogView: View"))
        assertTrue(content.contains("state.actions.navigate(ConfigEditorDestination.TYPEFACE)"))
        assertTrue(content.contains("state.actions.navigate(ConfigEditorDestination.HOOK_CHAIN_INTERFACE)"))
        assertTrue(overlay.contains("fun AppConfigEditorOverlay("))
        assertTrue(typefacePage.contains("fun AppTypefacePickerPage("))
        assertTrue(hookPage.contains("fun HookChainEditorPage("))
        assertTrue(editorAnimation.contains("fun ConfigEditorAnimatedContent("))
        assertTrue(templates.contains("AppTypefacePickerPage("))

        assertTrue(templates.contains("HookChainEditorPage("))
    }

    @Test
    fun composeEditorKeepsProcessActionsAndTypefaceTextContract() {
        val process = read("src/main/java/io/github/kwensiu/dpis/appconfig/AppConfigEditor.kt")
        val actions = read("src/main/java/io/github/kwensiu/dpis/appconfig/editor/EditorActions.kt")
        val gateway = read(
            "src/main/java/io/github/kwensiu/dpis/appconfig/ui/ComposeAppEditorActivityGateway.kt",
        )

        assertTrue(process.contains("enum class AppConfigProcessAction"))
        assertTrue(process.contains("START"))
        assertTrue(process.contains("RESTART"))
        assertTrue(process.contains("STOP"))
        assertTrue(actions.contains("host.executeProcessAction(AppConfigProcessAction.START)"))
        assertTrue(gateway.contains("fun typefaceSelectorText(typefaceId: String?): String"))
        assertTrue(gateway.contains("TypefaceSelectorLabels.selectorText(activity, typefaceId)"))
    }

    @Test
    fun appConfigWizardHintUsesNamedDimensions() {
        val coordinator = read(
            "src/main/java/io/github/kwensiu/dpis/ui/MainWorkspacePresentationCoordinator.kt",
        )
        assertTrue(coordinator.contains("AppConfigWizardStore.shouldShowAdvancedHint(context)"))
        assertTrue(coordinator.contains("AppConfigWizardStore.markAdvancedHintDismissed(context)"))
    }

    @Test
    fun editorDraftKeepsIndependentViewportInputs() {
        val draftSource = read("src/main/java/io/github/kwensiu/dpis/appconfig/editor/EditorDraft.kt")
        assertTrue(draftSource.contains("fun viewportInputFor(targetType: String?)"))
        assertTrue(draftSource.contains("fun withViewportInput(targetType: String?, value: String?)"))
        assertTrue(draftSource.contains("fun withViewportMode(targetType: String?)"))
    }

    private fun read(relativePath: String): String = SourceSmokeTestPaths.read(relativePath)
}
