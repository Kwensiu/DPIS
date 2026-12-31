package io.github.kwensiu.dpis.applist.ui

import android.graphics.drawable.Drawable
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import io.github.kwensiu.dpis.ui.appicon.rememberInstalledAppIconBitmap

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
