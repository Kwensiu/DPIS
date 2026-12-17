package io.github.kwensiu.dpis.ui.editor

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import io.github.kwensiu.dpis.ui.ConfigEditorDestination

/** Animates destinations inside one editor surface without replacing its sheet or detail pane. */
@Composable
internal fun ConfigEditorAnimatedContent(
    destination: ConfigEditorDestination,
    modifier: Modifier = Modifier,
    animateSize: Boolean = true,
    clipContentToAnimatedBounds: Boolean = true,
    mainContent: @Composable () -> Unit,
    hookContent: @Composable () -> Unit,
    typefaceContent: (@Composable () -> Unit)? = null
) {
    val editorPage = when {
        destination == ConfigEditorDestination.TYPEFACE -> ConfigEditorPage.TYPEFACE
        destination.isHookChain -> ConfigEditorPage.HOOK_CHAIN
        else -> ConfigEditorPage.MAIN
    }
    SheetDestinationAnimatedContent(
        targetState = editorPage,
        modifier = modifier,
        animateSize = animateSize,
        clipContentToAnimatedBounds = clipContentToAnimatedBounds,
        towardChild = { it != ConfigEditorPage.MAIN },
        label = "config-editor-destination",
    ) { targetPage ->
        when (targetPage) {
            ConfigEditorPage.TYPEFACE -> {
                if (typefaceContent != null) {
                    typefaceContent()
                } else {
                    mainContent()
                }
            }

            ConfigEditorPage.HOOK_CHAIN -> hookContent()
            ConfigEditorPage.MAIN -> mainContent()
        }
    }
}

private enum class ConfigEditorPage { MAIN, HOOK_CHAIN, TYPEFACE }
