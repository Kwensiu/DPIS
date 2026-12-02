package com.dpis.module.runtime.hooks

import android.content.SharedPreferences
import java.lang.reflect.Executable

interface HookBackend {
    val apiVersion: Int

    fun hook(executable: Executable): HookBuilder

    fun getRemotePreferences(group: String): SharedPreferences

    fun log(priority: Int, tag: String, message: String)

    enum class ExceptionMode {
        NONE,
        PROTECTIVE,
    }

    interface HookBuilder {
        fun setPriority(priority: Int): HookBuilder

        fun setId(id: String): HookBuilder

        fun setExceptionMode(mode: ExceptionMode): HookBuilder

        /** Returns only after framework registration succeeds; installation failures must propagate. */
        fun intercept(hooker: Hooker): HookHandle
    }

    fun interface Hooker {
        @Throws(Throwable::class)
        fun intercept(chain: Chain): Any?
    }

    interface Chain {
        val thisObject: Any?
        val args: List<Any?>

        fun getArg(index: Int): Any?

        @Throws(Throwable::class)
        fun proceed(): Any?

        @Throws(Throwable::class)
        fun proceed(args: Array<Any?>): Any?
    }

    interface HookHandle {
        val id: String
        val executable: Executable

        fun unhook()

        fun replaceHook(hooker: Hooker)
    }
}
