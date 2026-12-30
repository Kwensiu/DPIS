package io.github.kwensiu.dpis.applist.ui

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.statusBars
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.Dp
import io.github.kwensiu.dpis.appconfig.editor.EditorPresentation
import io.github.kwensiu.dpis.ui.workspace.WorkspaceTwoPaneMinWidth

/** Phone/tablet destination. The landscape detail reads its own state, separately from the catalog. */
internal fun shouldUseAppListTwoPane(isLandscape: Boolean, maxWidth: Dp): Boolean =
    isLandscape && maxWidth >= WorkspaceTwoPaneMinWidth

@Composable
internal fun AppListWorkspace(
    state: AppListPresentation.State,
    padding: PaddingValues,
    editorState: () -> EditorPresentation.State?,
) {
    BoxWithConstraints {
        val twoPane = shouldUseAppListTwoPane(
            isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE,
            maxWidth = maxWidth,
        )
        val topSafePadding = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
        Row(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainer)) {
            AppCatalogScreen(
                state = state,
                topSafePadding = topSafePadding,
                bottomPadding = padding.calculateBottomPadding(),
                modifier = Modifier.fillMaxHeight().then(
                    if (twoPane) Modifier.weight(1f) else Modifier.fillMaxWidth(),
                ),
            )
            if (twoPane) {
                VerticalDivider(
                    modifier = Modifier.fillMaxHeight(),
                    color = MaterialTheme.colorScheme.outlineVariant,
                )
                AppCatalogDetailPane(
                    editorState = editorState,
                    topSafePadding = topSafePadding,
                    bottomPadding = padding.calculateBottomPadding(),
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                )
            }
        }
    }
}
