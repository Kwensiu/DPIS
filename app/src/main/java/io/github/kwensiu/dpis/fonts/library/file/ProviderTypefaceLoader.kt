package io.github.kwensiu.dpis.fonts.library.file

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Typeface
import io.github.kwensiu.dpis.fonts.provider.FontFileProvider
import java.lang.reflect.Method

/** Loads an imported face through the guarded provider without file-path access. */
object ProviderTypefaceLoader {
    @JvmStatic
    fun load(typefaceId: String?, ttcIndex: Int): Typeface? {
        val context = resolveCurrentApplication()
        if (context == null || typefaceId.isNullOrBlank()) return null
        return try {
            context.contentResolver.openFileDescriptor(
                FontFileProvider.buildFaceUri(typefaceId),
                "r"
            )
                ?.use { descriptor -> TypefaceLoader.load(descriptor.fileDescriptor, ttcIndex) }
        } catch (_: Throwable) {
            null
        }
    }

    // Package-load hooks run before callers receive a target Context. This guarded,
    // UID-authorized provider bootstrap fails closed so the regular loader fallbacks run.
    @SuppressLint("PrivateApi", "DiscouragedPrivateApi")
    private fun resolveCurrentApplication(): Context? {
        return try {
            val activityThread = Class.forName(
                "android.app.ActivityThread",
                false,
                ClassLoader.getSystemClassLoader()
            )
            val currentApplication: Method = activityThread.getDeclaredMethod("currentApplication")
            currentApplication.invoke(null) as? Context
        } catch (_: Throwable) {
            null
        }
    }
}
