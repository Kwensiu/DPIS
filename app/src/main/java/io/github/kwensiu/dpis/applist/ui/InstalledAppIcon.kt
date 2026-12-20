package io.github.kwensiu.dpis.applist.ui

import android.graphics.drawable.Drawable
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.lazy.LazyListState
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.distinctUntilChanged
import io.github.kwensiu.dpis.applist.AppListItem
import io.github.kwensiu.dpis.ui.appicon.InstalledAppIconCache
import io.github.kwensiu.dpis.ui.appicon.rememberInstalledAppIconBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun InstalledAppIconImage(
    packageName: String,
    initialIcon: Drawable?,
    sizePx: Int,
    modifier: Modifier = Modifier,
) {
    val icon = rememberInstalledAppIconBitmap(packageName, initialIcon, sizePx)
    if (icon != null) {
        Image(
            bitmap = icon,
            contentDescription = null,
            modifier = modifier.fillMaxSize(),
            contentScale = ContentScale.Fit,
        )
    } else {
        Box(modifier)
    }
}

@Composable
internal fun PrefetchVisibleAppIcons(
    listState: LazyListState,
    items: List<AppListItem>,
    sizePx: Int,
) {
    val context = LocalContext.current.applicationContext
    val latestItems by rememberUpdatedState(items)
    LaunchedEffect(listState, sizePx) {
        snapshotFlow {
            val currentItems = latestItems
            if (currentItems.isEmpty() || sizePx <= 0) return@snapshotFlow null
            val visible = listState.layoutInfo.visibleItemsInfo
            val first = visible.firstOrNull()?.index ?: 0
            val last = visible.lastOrNull()?.index ?: 0
            first to last
        }.distinctUntilChanged().collect { range ->
            if (range == null) return@collect
            val currentItems = latestItems
            if (currentItems.isEmpty()) return@collect
            val (first, last) = range
            val from = (first - 8).coerceAtLeast(0)
            val to = (last + 16).coerceAtMost(currentItems.lastIndex)
            if (from > to) return@collect
            withContext(Dispatchers.IO) {
                for (index in from..to) {
                    val item = currentItems[index]
                    InstalledAppIconCache.loadBitmap(
                        context,
                        item.packageName,
                        item.icon,
                        sizePx,
                    )
                }
            }
        }
    }
}
