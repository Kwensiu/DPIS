package io.github.kwensiu.dpis.runtime.font

import io.github.kwensiu.dpis.diagnostics.DpisLog
import java.util.Collections

internal object FlutterNativeLibrary {
    private val loadGate = FlutterNativeLibraryLoadGate()
    private val loggedCallStages = Collections.synchronizedSet(mutableSetOf<String>())

    fun isLoaded(): Boolean = loadGate.isLoaded()

    @Suppress("TooGenericExceptionCaught")
    fun <T> call(
        stage: String,
        callerClass: Class<*>,
        jniOwnerClass: Class<*>,
        resolveLibraryPath: () -> String?,
        call: () -> T,
    ): T {
        val context = callContext(stage, callerClass, jniOwnerClass)
        if (loggedCallStages.add(stage)) {
            DpisLog.i("DPIS_FONT Flutter native JNI call: $context")
        }
        return try {
            requireStableClassLoader(callerClass, jniOwnerClass, context)
            load(stage, callerClass, jniOwnerClass, resolveLibraryPath)
            call()
        } catch (throwable: Throwable) {
            DpisLog.e("DPIS_FONT Flutter native JNI call failed: $context", throwable)
            throw throwable
        }
    }

    // System.loadLibrary is attempted first; this guarded absolute-path fallback supports exported OEM ABI assets.
    @Suppress("UnsafeDynamicallyLoadedCode")
    private fun load(
        stage: String,
        callerClass: Class<*>,
        jniOwnerClass: Class<*>,
        resolveLibraryPath: () -> String?,
    ) {
        loadGate.ensureLoaded {
            val context = callContext("loadNativeLibrary stage=$stage", callerClass, jniOwnerClass)
            requireStableClassLoader(callerClass, jniOwnerClass, context)
            val loaderClass = FlutterNativeLibrary::class.java
            check(loaderClass.classLoader === jniOwnerClass.classLoader) {
                "Flutter native load ClassLoader mismatch: $context, " +
                    "loaderClass=${loaderClass.name}, " +
                    "loaderClassLoader=${classLoaderIdentity(loaderClass.classLoader)}"
            }
            DpisLog.i(
                "DPIS_FONT Flutter native load started: $context, " +
                    "loaderClass=${loaderClass.name}, " +
                    "loaderClassLoader=${classLoaderIdentity(loaderClass.classLoader)}",
            )
            try {
                System.loadLibrary("dpis_native")
                DpisLog.i("DPIS_FONT Flutter native load succeeded: method=System.loadLibrary, $context")
            } catch (firstError: UnsatisfiedLinkError) {
                DpisLog.e(
                    "DPIS_FONT Flutter native load failed: method=System.loadLibrary, $context",
                    firstError,
                )
                val path = resolveLibraryPath() ?: throw firstError
                DpisLog.i(
                    "DPIS_FONT Flutter native load fallback: method=System.load, path=$path, $context",
                )
                try {
                    System.load(path)
                    DpisLog.i(
                        "DPIS_FONT Flutter native load succeeded: method=System.load, path=$path, $context",
                    )
                } catch (secondError: UnsatisfiedLinkError) {
                    secondError.addSuppressed(firstError)
                    DpisLog.e(
                        "DPIS_FONT Flutter native load failed: method=System.load, path=$path, $context",
                        secondError,
                    )
                    throw secondError
                }
            }
        }
    }

    private fun requireStableClassLoader(
        callerClass: Class<*>,
        jniOwnerClass: Class<*>,
        context: String,
    ) {
        check(callerClass.classLoader === jniOwnerClass.classLoader) {
            "Flutter native JNI ClassLoader mismatch: $context"
        }
    }

    private fun callContext(
        stage: String,
        callerClass: Class<*>,
        jniOwnerClass: Class<*>,
    ): String =
        "stage=$stage, callerClass=${callerClass.name}, " +
            "callerLoader=${classLoaderIdentity(callerClass.classLoader)}, " +
            "jniOwnerClass=${jniOwnerClass.name}, " +
            "jniOwnerLoader=${classLoaderIdentity(jniOwnerClass.classLoader)}, " +
            "sameClassLoader=${callerClass.classLoader === jniOwnerClass.classLoader}, " +
            "thread=${Thread.currentThread().name}"

    private fun classLoaderIdentity(classLoader: ClassLoader?): String =
        classLoader?.let {
            "${it.javaClass.name}@${Integer.toHexString(System.identityHashCode(it))}"
        } ?: "bootstrap"
}
