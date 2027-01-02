package io.github.kwensiu.dpis.about.ui

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.tooling.preview.Preview
import io.github.kwensiu.dpis.R
import io.github.kwensiu.dpis.about.OpenSourceLicenseItem
import io.github.kwensiu.dpis.ui.WatchUiMode
import io.github.kwensiu.dpis.ui.design.ComposeDesignSystem
import io.github.kwensiu.dpis.ui.design.rememberClickAction
import io.github.kwensiu.dpis.ui.design.setFeatureContent
import io.github.kwensiu.dpis.ui.wear.WearOpenSourceLicenseContent
import io.github.kwensiu.dpis.ui.workspace.LazySecondaryPageScaffold
import io.github.kwensiu.dpis.ui.workspace.dpisSegmentedShapes
import io.github.kwensiu.dpis.ui.workspace.segmentedRowColors
import com.mikepenz.aboutlibraries.Libs
import com.mikepenz.aboutlibraries.ui.compose.android.produceLibraries

@Composable
fun OpenSourceLicenseContent(
    onBack: () -> Unit,
    onOpenUrl: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val libraries by produceLibraries(R.raw.aboutlibraries)
    val items = remember(libraries) {
        resolvePhoneLicenseItems(context, libraries)
    }
    OpenSourceLicenseContent(
        items = items,
        onBack = onBack,
        onOpenUrl = onOpenUrl,
        modifier = modifier,
    )
}

@Composable
fun OpenSourceLicenseContent(
    items: List<OpenSourceLicenseItem>,
    onBack: () -> Unit,
    onOpenUrl: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var selectedItem by remember { mutableStateOf<OpenSourceLicenseItem?>(null) }
    selectedItem?.let { item ->
        LicenseDetailDialog(
            item = item,
            onOpenUrl = onOpenUrl,
            onDismiss = { selectedItem = null },
        )
    }
    val total = items.size
    val firstShapes = dpisSegmentedShapes(index = 0, count = total)
    val middleShapes = dpisSegmentedShapes(index = 1.coerceAtMost(total - 1), count = total)
    val lastShapes = dpisSegmentedShapes(index = (total - 1).coerceAtLeast(0), count = total)
    val rowColors = segmentedRowColors()
    LazySecondaryPageScaffold(
        modifier = modifier.fillMaxSize(),
        titleRes = R.string.open_source_license,
        onBack = onBack,
        verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
    ) {
        items(
            count = total,
            key = { index -> items[index].listKey ?: index },
            contentType = { "license_entry" },
        ) { index ->
            val item = items[index]
            val select = rememberClickAction { selectedItem = item }
            LicenseEntry(
                item = item,
                shapes = when {
                    total == 1 -> firstShapes
                    index == 0 -> firstShapes
                    index == total - 1 -> lastShapes
                    else -> middleShapes
                },
                colors = rowColors,
                onClick = select,
            )
        }
    }
}

@Composable
private fun LicenseEntry(
    item: OpenSourceLicenseItem,
    shapes: androidx.compose.material3.ListItemShapes,
    colors: androidx.compose.material3.ListItemColors,
    onClick: () -> Unit,
) {
    SegmentedListItem(
        modifier = Modifier.fillMaxWidth(),
        onClick = onClick,
        shapes = shapes,
        colors = colors,
        supportingContent = { Text(item.summary) },
        content = { Text(item.name) },
    )
}

@Preview(showBackground = true)
@Composable
private fun OpenSourceLicenseContentPreview() {
    ComposeDesignSystem(darkTheme = false) {
        OpenSourceLicenseContent(
            items = listOf(
                OpenSourceLicenseItem(
                    "DPIS",
                    "GPL-3.0-or-later",
                    "License detail",
                    "https://github.com/Kwensiu/DPIS",
                ),
            ),
            onBack = {},
            onOpenUrl = {},
        )
    }
}

fun ComponentActivity.installOpenSourceLicenses(onOpenUrl: (String) -> Unit) {
    val wearItems = if (WatchUiMode.shouldUseCompactUi(this)) {
        OpenSourceLicenseItems.load(this)
    } else {
        emptyList()
    }
    setFeatureContent {
        if (WatchUiMode.shouldUseCompactUi(this@installOpenSourceLicenses)) {
            WearOpenSourceLicenseContent(
                items = wearItems,
                onOpenUrl = onOpenUrl,
            )
        } else {
            OpenSourceLicenseContent(
                onBack = ::finish,
                onOpenUrl = onOpenUrl,
            )
        }
    }
}

internal fun resolvePhoneLicenseItems(
    context: Context,
    libraries: Libs?,
): List<OpenSourceLicenseItem> {
    val project = OpenSourceLicenseItems.projectItem(context)
    if (libraries == null) {
        return listOf(project)
    }
    val mapped = libraries.libraries
        .map { OpenSourceLicenseItems.fromLibrary(it, context) }
        .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })
    return if (mapped.isEmpty()) {
        listOf(
            project,
            OpenSourceLicenseItems.emptyItem(
                context,
                context.getString(R.string.open_source_license_empty),
            ),
        )
    } else {
        listOf(project) + mapped
    }
}
