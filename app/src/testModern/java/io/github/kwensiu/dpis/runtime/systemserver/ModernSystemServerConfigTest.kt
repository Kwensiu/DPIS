package io.github.kwensiu.dpis.runtime.systemserver

import android.os.Process
import com.android.server.wm.ActivityRecord
import io.github.kwensiu.dpis.FakePrefs
import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.runtime.hooks.HookBackend
import io.github.kwensiu.dpis.runtime.hooks.HookCapabilitiesResolver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test
import java.lang.reflect.Executable

class ModernSystemServerConfigTest {
    @Test
    fun installAndReplacementOpenIndependentLazySnapshotsAndRefreshAtTheirOwnTtl() {
        val backend = Backend()
        val capabilities = HookCapabilitiesResolver.fromBackend(backend)
        val installStore = DpisConfigStore(FakePrefs()).apply { setSystemServerHooksEnabled(true) }
        val callbackStore = DpisConfigStore(FakePrefs()).apply { setSystemServerHooksEnabled(false) }
        var now = 100L
        var available = true
        var opens = 0
        val openConfigStore = {
            opens++
            check(available) { "remote config unavailable" }
            callbackStore
        }
        HookInstaller.resetForHotReload()
        Process.setTestIdentity(1, 1000)
        try {
            HookInstaller.install(
                backend, installStore, capabilities, ActivityRecord::class.java.classLoader,
                openConfigStore, snapshotClock = { now },
            )
            val handle = backend.configDispatchHandle
            val registered = handle.hooker
            assertEquals(0, opens)

            forwardOriginal(registered)
            assertEquals(1, opens)

            assertEquals(1, HookInstaller.replaceOldGenerationHooks(
                openConfigStore, capabilities, listOf(handle), snapshotClock = { now },
            ))
            assertEquals(1, opens)
            val replacement = handle.hooker
            now = 600L
            available = false
            forwardOriginal(replacement)
            assertEquals(2, opens)

            now = 2_099L
            forwardOriginal(registered)
            forwardOriginal(replacement)
            assertEquals(2, opens)

            available = true
            now = 2_100L
            forwardOriginal(registered)
            forwardOriginal(replacement)
            assertEquals(3, opens)

            now = 2_600L
            forwardOriginal(replacement)
            assertEquals(4, opens)
        } finally {
            Process.clearTestIdentity()
            HookInstaller.resetForHotReload()
            HookDiagnostics.flushPending()
        }
    }

    private fun forwardOriginal(hooker: HookBackend.Hooker) {
        val original = Any()
        val chain = object : HookBackend.Chain {
            override val thisObject: Any? = null
            override val args: List<Any?> = emptyList()
            override fun getArg(index: Int): Any? = args[index]
            override fun proceed(): Any = original
            override fun proceed(args: Array<Any?>): Any = original
        }
        assertSame(original, hooker.intercept(chain))
    }

    private class Backend : HookBackend {
        override val apiVersion = 102
        lateinit var configDispatchHandle: Handle
            private set

        override fun log(priority: Int, tag: String, message: String) = Unit

        override fun hook(executable: Executable) = object : HookBackend.HookBuilder {
            private var id = ""
            override fun setPriority(priority: Int) = this
            override fun setId(id: String) = apply { this.id = id }
            override fun setExceptionMode(mode: HookBackend.ExceptionMode) = this
            override fun intercept(hooker: HookBackend.Hooker): HookBackend.HookHandle =
                Handle(executable, id, hooker).also {
                    if (executable.declaringClass == ActivityRecord::class.java) configDispatchHandle = it
                }
        }
    }

    private class Handle(
        override val executable: Executable,
        override val id: String,
        var hooker: HookBackend.Hooker,
    ) : HookBackend.HookHandle {
        override fun unhook() = Unit
        override fun replaceHook(hooker: HookBackend.Hooker) {
            this.hooker = hooker
        }
    }
}
