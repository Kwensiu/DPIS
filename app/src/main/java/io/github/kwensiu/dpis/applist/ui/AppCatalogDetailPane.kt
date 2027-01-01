package io.github.kwensiu.dpis.applist.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.kwensiu.dpis.R
import io.github.kwensiu.dpis.appconfig.editor.EditorPresentation
import io.github.kwensiu.dpis.appconfig.ui.AppConfigEditorContent
import io.github.kwensiu.dpis.fonts.ui.AppHookChainEditorPage
import io.github.kwensiu.dpis.fonts.ui.AppTypefacePickerPage
import io.github.kwensiu.dpis.ui.ConfigEditorDestination
import io.github.kwensiu.dpis.ui.editor.ConfigEditorAnimatedContent

@Composable
internal fun AppCatalogDetailPane(
    editorState: () -> EditorPresentation.State?,
    topSafePadding: Dp,
    bottomPadding: Dp,
    modifier: Modifier = Modifier,
) {
    val editor = editorState()
    Box(modifier, contentAlignment = Alignment.Center) {
        if (editor == null) {
            Column(
                modifier = Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_apps_24),
                    contentDescription = null,
                    modifier = Modifier.size(48.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = stringResource(R.string.land_detail_empty_title),
                    modifier = Modifier.padding(top = 10.dp),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = stringResource(R.string.land_detail_empty_message),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        } else {
            ConfigEditorAnimatedContent(
                destination = editor.destination,
                mainContent = {
                    AppConfigEditorContent(
                        state = editor,
                        showInlineHeaderControls = true,
                        extraTopPadding = topSafePadding,
                    )
                },
                hookContent = {
                    AppHookChainEditorPage(
                        state = editor,
                        modifier = Modifier.padding(top = topSafePadding),
                        bottomPadding = bottomPadding,
                    )
                },
                typefaceContent = {
                    AppTypefacePickerPage(
                        selectedTypefaceId = editor.draft.selectedTypefaceId.orEmpty(),
                        onTypefaceSelected = { typefaceId ->
                            editor.actions.updateTypeface(typefaceId.orEmpty())
                            editor.actions.navigate(ConfigEditorDestination.MAIN)
                        },
                        onBack = { editor.actions.navigate(ConfigEditorDestination.MAIN) },
                        modifier = Modifier.padding(top = topSafePadding),
                    )
                },
            )
        }
    }
}
