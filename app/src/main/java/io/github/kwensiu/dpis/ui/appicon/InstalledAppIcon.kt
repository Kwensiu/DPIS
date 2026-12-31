package io.github.kwensiu.dpis.ui.appicon

import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.util.LruCache
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.graphics.createBitmap
import androidx.core.graphics.drawable.toDrawable
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

internal object InstalledAppIconCache {
    private val maxCacheBytes = (Runtime.getRuntime().maxMemory() / 8)
        .coerceIn(4L * 1024 * 1024, 32L * 1024 * 1024)
        .toInt()
    private val bitmaps = object : LruCache<String, Bitmap>(maxCacheBytes) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    fun peek(packageName: String, sizePx: Int): Bitmap? =
        bitmaps.get(cacheKey(packageName, sizePx))?.takeUnless { it.isRecycled }

    private class IconLoadLock {
        val mutex = Mutex()
        val users = AtomicInteger(0)
    }

    private val loadSemaphore = Semaphore(4)
    private val loadLocks = ConcurrentHashMap<String, IconLoadLock>()

    private fun acquireLock(key: String): IconLoadLock =
        loadLocks.compute(key) { _, existing ->
            (existing ?: IconLoadLock()).also { it.users.incrementAndGet() }
        }!!

    private fun releaseLock(key: String, lock: IconLoadLock) {
        loadLocks.computeIfPresent(key) { _, current ->
            if (current !== lock || current.users.decrementAndGet() > 0) current else null
        }
    }

    suspend fun loadBitmap(
        context: Context,
        packageName: String,
        initialIcon: Drawable?,
        sizePx: Int,
    ): Bitmap? {
        if (sizePx <= 0) return null
        val key = cacheKey(packageName, sizePx)
        peek(packageName, sizePx)?.let { return it }
        val lock = acquireLock(key)
        return try {
            lock.mutex.withLock {
                peek(packageName, sizePx)?.let { return@withLock it }
                loadSemaphore.withPermit {
                    withContext(Dispatchers.IO) {
                        val drawable = initialIcon ?: loadDrawable(context, packageName)
                            ?: return@withContext null
                        val bitmap = rasterize(drawable, sizePx, context.resources)
                            ?: return@withContext null
                        bitmap.prepareToDraw()
                        bitmaps.put(key, bitmap)
                        bitmap
                    }
                }
            }
        } finally {
            releaseLock(key, lock)
        }
    }

    private fun loadDrawable(context: Context, packageName: String): Drawable? = try {
        context.packageManager.getApplicationIcon(packageName)
    } catch (_: PackageManager.NameNotFoundException) {
        null
    } catch (_: RuntimeException) {
        null
    }

    private fun rasterize(drawable: Drawable, sizePx: Int, resources: Resources): Bitmap? {
        val renderDrawable = if (drawable is BitmapDrawable) {
            val source = drawable.bitmap ?: return null
            if (source.isRecycled) return null
            if (source.config == Bitmap.Config.HARDWARE) {
                val softwareCopy = source.copy(Bitmap.Config.ARGB_8888, false) ?: return null
                softwareCopy.toDrawable(resources)
            } else drawable
        } else drawable
        val bitmap = createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        renderDrawable.setBounds(0, 0, sizePx, sizePx)
        renderDrawable.draw(canvas)
        return bitmap
    }

    private fun cacheKey(packageName: String, sizePx: Int): String = "$packageName@$sizePx"
}

@Composable
internal fun rememberInstalledAppIcon(packageName: String, initialIcon: Drawable?): Drawable? {
    val context = LocalContext.current
    val icon by produceState<Drawable?>(initialValue = initialIcon, key1 = packageName) {
        value = initialIcon ?: withContext(Dispatchers.IO) {
            try {
                context.applicationContext.packageManager.getApplicationIcon(packageName)
            } catch (_: PackageManager.NameNotFoundException) {
                null
            } catch (_: RuntimeException) {
                null
            }
        }
    }
    return icon
}

@Composable
internal fun rememberInstalledAppIconBitmap(
    packageName: String,
    initialIcon: Drawable?,
    sizePx: Int,
    load: Boolean = true,
): ImageBitmap? {
    val context = LocalContext.current
    val cached = InstalledAppIconCache.peek(packageName, sizePx)
    if (cached != null) {
        return remember(packageName, sizePx, cached) { cached.asImageBitmap() }
    }
    var bitmap by remember(packageName, sizePx) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(packageName, sizePx, load) {
        if (bitmap == null && load) {
            bitmap = InstalledAppIconCache.loadBitmap(
                context.applicationContext,
                packageName,
                initialIcon,
                sizePx,
            )
        }
    }
    return bitmap?.let { remember(packageName, sizePx, it) { it.asImageBitmap() } }
}
