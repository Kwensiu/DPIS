package io.github.kwensiu.dpis.runtime.font

internal class FlutterNativeLibraryLoadGate {
    private val lock = Any()

    @Volatile
    private var loaded = false

    fun isLoaded(): Boolean = loaded

    fun ensureLoaded(loadLibrary: () -> Unit) {
        synchronized(lock) {
            if (loaded) return
            loadLibrary()
            loaded = true
        }
    }
}
