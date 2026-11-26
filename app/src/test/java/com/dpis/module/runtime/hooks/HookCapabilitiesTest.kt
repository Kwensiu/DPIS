package com.dpis.module.runtime.hooks

import android.content.SharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Executable

class HookCapabilitiesTest {
    @Test
    fun legacyNeverAssignsModernIdentitiesOrReplacesCallbacks() {
        val capabilities = HookCapabilitiesResolver.fromBackend(Backend(82))
        val builder = Builder()
        val handle = Handle()

        assertEquals(82, capabilities.apiVersion())
        assertFalse(capabilities.supportsStableHookIds())
        assertFalse(capabilities.supportsHotReloadCallbacks())
        assertSame(builder, capabilities.applyStableHookId(builder, "resource.read"))
        assertNull(builder.assignedId)
        assertNull(capabilities.readHookId(handle))
        assertNull(capabilities.replaceHook(handle, HookBackend.Hooker { null }))
        assertEquals(0, handle.replacements)
    }

    @Test
    fun unsupportedModernHostIsRejectedRatherThanPresentedAsLegacy() {
        val failure =
            runCatching { HookCapabilitiesResolver.fromBackend(Backend(101)) }.exceptionOrNull()

        assertTrue(failure is IllegalStateException)
    }

    @Test
    fun absentBackendDoesNotInventAFrameworkVersion() {
        val capabilities = HookCapabilitiesResolver.fromBackend(null)

        assertEquals(0, capabilities.apiVersion())
        assertFalse(capabilities.supportsStableHookIds())
        assertFalse(capabilities.supportsHotReloadCallbacks())
    }

    @Test
    fun modernIdentityAndReplacementUseTheSameExistingHandle() {
        val capabilities = HookCapabilitiesResolver.fromBackend(Backend(102))
        val builder = Builder()
        val handle = Handle()

        assertTrue(capabilities.supportsStableHookIds())
        assertTrue(capabilities.supportsHotReloadCallbacks())
        assertSame(builder, capabilities.applyStableHookId(builder, "resource.read"))
        assertEquals("resource.read", builder.assignedId)
        assertEquals("existing", capabilities.readHookId(handle))
        assertSame(handle, capabilities.replaceHook(handle, HookBackend.Hooker { null }))
        assertEquals(1, handle.replacements)
    }

    private class Backend(override val apiVersion: Int) : HookBackend {
        override fun hook(executable: Executable): HookBackend.HookBuilder =
            error("Unexpected registration")

        override fun getRemotePreferences(group: String): SharedPreferences =
            error("Unexpected preferences read")

        override fun log(priority: Int, tag: String, message: String) = Unit
    }

    private class Builder : HookBackend.HookBuilder {
        var assignedId: String? = null
        override fun setPriority(priority: Int): HookBackend.HookBuilder = this
        override fun setId(id: String): HookBackend.HookBuilder = apply { assignedId = id }
        override fun setExceptionMode(mode: HookBackend.ExceptionMode): HookBackend.HookBuilder =
            this

        override fun intercept(hooker: HookBackend.Hooker): HookBackend.HookHandle =
            error("Unexpected registration")
    }

    private class Handle : HookBackend.HookHandle {
        override val id: String = "existing"
        override val executable: Executable get() = error("Unexpected executable read")
        var replacements = 0
        override fun unhook() = error("Unexpected unhook")
        override fun replaceHook(hooker: HookBackend.Hooker) {
            replacements++
        }
    }
}
