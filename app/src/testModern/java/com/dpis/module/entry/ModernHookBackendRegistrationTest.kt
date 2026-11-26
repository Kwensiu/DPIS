package com.dpis.module.entry

import com.dpis.module.runtime.hooks.HookBackend
import io.github.libxposed.api.XposedInterface
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Test
import java.lang.reflect.Proxy

class ModernHookBackendRegistrationTest {
    @Test
    fun registrationFailurePropagatesWithoutReturningAnInstalledHandle() {
        val failure = IllegalStateException("framework rejected registration")
        val framework = FrameworkRegistration(failure)
        val backend = ModernHookBackend(framework.api)

        val thrown = assertThrows(IllegalStateException::class.java) {
            backend.hook(framework.target).intercept { chain -> chain.proceed() }
        }

        assertSame(failure, thrown)
        assertEquals(1, framework.registrationCalls)
    }

    @Test
    fun registeredHookPreservesOptionsAndUsesTheFrameworkHandleForReplacementAndRemoval() {
        val framework = FrameworkRegistration()
        val backend = ModernHookBackend(framework.api)

        val handle = backend.hook(framework.target)
            .setPriority(731)
            .setId("dpis.test.registration")
            .setExceptionMode(HookBackend.ExceptionMode.PROTECTIVE)
            .intercept { chain -> chain.proceed() }

        assertEquals(731, framework.priority)
        assertEquals("dpis.test.registration", framework.id)
        assertSame(XposedInterface.ExceptionMode.PASSTHROUGH, framework.exceptionMode)
        assertSame(framework.target, handle.executable)
        assertEquals("dpis.test.registration", handle.id)
        assertEquals(1, framework.registrationCalls)
        assertNotNull(framework.registeredHooker)

        handle.replaceHook { chain -> chain.proceed() }
        handle.unhook()

        assertEquals(1, framework.replacementCalls)
        assertEquals(1, framework.unhookCalls)
        assertEquals(1, framework.registrationCalls)
        assertNotNull(framework.replacementHooker)
    }

    private class FrameworkRegistration(private val failure: RuntimeException? = null) {
        val target = String::class.java.getDeclaredMethod("length")
        var priority: Int? = null
        var id: String? = null
        var exceptionMode: XposedInterface.ExceptionMode? = null
        var registrationCalls = 0
        var replacementCalls = 0
        var unhookCalls = 0
        var registeredHooker: XposedInterface.Hooker? = null
        var replacementHooker: XposedInterface.Hooker? = null

        private lateinit var frameworkHandle: XposedInterface.HookHandle
        private lateinit var builder: XposedInterface.HookBuilder
        val api: XposedInterface

        init {
            frameworkHandle = apiProxy { name, args ->
                when (name) {
                    "getExecutable" -> target
                    "getId" -> id
                    "replaceHook" -> {
                        replacementCalls++
                        replacementHooker = args.single() as XposedInterface.Hooker
                        frameworkHandle
                    }

                    "unhook" -> {
                        unhookCalls++
                        null
                    }

                    else -> error("Unexpected framework handle call: $name")
                }
            }
            builder = apiProxy { name, args ->
                when (name) {
                    "setPriority" -> {
                        priority = args.single() as Int; builder
                    }

                    "setId" -> {
                        id = args.single() as String; builder
                    }

                    "setExceptionMode" -> {
                        exceptionMode = args.single() as XposedInterface.ExceptionMode
                        builder
                    }

                    "intercept" -> {
                        registrationCalls++
                        registeredHooker = args.single() as XposedInterface.Hooker
                        failure?.let { throw it }
                        frameworkHandle
                    }

                    else -> error("Unexpected framework builder call: $name")
                }
            }
            api = apiProxy { name, args ->
                when (name) {
                    "getApiVersion" -> 102
                    "hook" -> {
                        assertSame(target, args.single())
                        builder
                    }

                    else -> error("Unexpected framework API call: $name")
                }
            }
        }
    }

    private companion object {
        inline fun <reified T> apiProxy(crossinline call: (String, Array<out Any?>) -> Any?): T =
            Proxy.newProxyInstance(
                T::class.java.classLoader,
                arrayOf(T::class.java)
            ) { _, method, args ->
                call(method.name, args.orEmpty())
            } as T
    }
}
