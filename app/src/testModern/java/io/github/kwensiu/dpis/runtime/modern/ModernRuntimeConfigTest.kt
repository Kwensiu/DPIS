package io.github.kwensiu.dpis.runtime.modern

import android.content.SharedPreferences
import android.content.pm.ApplicationInfo
import android.os.Process
import io.github.kwensiu.dpis.FakePrefs
import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.diagnostics.DpisLog
import io.github.kwensiu.dpis.diagnostics.RuntimeBridgeEvents
import io.github.kwensiu.dpis.fonts.library.store.LibraryStore
import io.github.kwensiu.dpis.entry.ModernHookEntry
import io.github.kwensiu.dpis.hooks.ProcessRuntimeSnapshotRegistry
import io.github.kwensiu.dpis.runtime.RuntimeCoordinator
import io.github.kwensiu.dpis.runtime.installation.PackageReadySupplements
import io.github.kwensiu.dpis.runtime.installation.RuntimeConfiguration
import io.github.kwensiu.dpis.runtime.installation.RuntimeHookInstallation
import io.github.kwensiu.dpis.runtime.installation.RuntimeInstallLog
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModuleInterface
import org.junit.After
import org.junit.Before
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.lang.reflect.Proxy

class ModernRuntimeConfigTest {
    @get:Rule val temp = TemporaryFolder()

    @Before
    fun useAppProcessIdentity() {
        Process.setTestIdentity(1, OWNER_USER * 100_000 + 10_088)
    }

    @After
    fun resetRuntimeObservation() {
        Process.clearTestIdentity()
        DpisLog.setAppLogSink(null)
        DpisLog.setLoggingEnabled(true)
        ProcessRuntimeSnapshotRegistry.clearForHotReload()
        RuntimeBridgeEvents.setBridgeSink(null)
    }

    @Test
    fun coldReadCachesTheOwnerStoreAndFailedReloadKeepsItUntilSuccessfulReload() {
        val remote = RemotePreferences()
        DpisConfigStore(remote.preferences).setGlobalLogEnabled(false)
        val configuration = RuntimeConfiguration(ModernHookBackend(remote.api), remote::openConfigStore)
        assertTrue(remote.groups.isEmpty())

        val first = configuration.store()
        assertEquals(OWNER_USER, first.packageConfigOwnerUserId())
        assertFalse(first.isGlobalLogEnabled())
        assertSame(first, configuration.store())
        assertEquals(listOf(GROUP), remote.groups)

        remote.available = false
        assertThrows(UnsupportedOperationException::class.java) { configuration.reloadStore() }
        assertSame(first, configuration.store())
        assertEquals(listOf(GROUP, GROUP), remote.groups)

        remote.available = true
        remote.preferences = FakePrefs()
        DpisConfigStore(remote.preferences).setGlobalLogEnabled(true)
        val reloaded = configuration.reloadStore()
        assertTrue(reloaded.isGlobalLogEnabled())
        assertSame(reloaded, configuration.store())
        assertEquals(listOf(GROUP, GROUP, GROUP), remote.groups)
    }

    @Test
    fun failedColdReadCanRecoverAndUnresolvedOwnerStillFails() {
        val remote = RemotePreferences().apply { available = false }
        val configuration = RuntimeConfiguration(ModernHookBackend(remote.api), remote::openConfigStore)
        val failure = assertThrows(UnsupportedOperationException::class.java) { configuration.store() }
        assertEquals("Modern runtime requires libxposed remote preferences", failure.message)

        Process.setTestIdentity(1, -1)
        val ownerFailure = assertThrows(UnsupportedOperationException::class.java) {
            remote.openConfigStore()
        }
        assertEquals("Cannot resolve runtime archive owner", ownerFailure.message)
        useAppProcessIdentity()
        remote.available = true
        assertEquals(OWNER_USER, configuration.store().packageConfigOwnerUserId())
        assertEquals(List(3) { GROUP }, remote.groups)
    }

    @Test
    fun fontCatalogReadsTheSameGroupWithoutAPrivateImportDirectory() {
        val remote = RemotePreferences()
        val local = LibraryStore(remote.preferences, temp.newFolder())
        val source = temp.newFile("Example.ttf").apply { writeText("font fixture") }
        val imported = local.registerCopiedFont(source, source.name, 1234L)

        val catalog = ModernHookEntry.openFontLibrary(remote.api)
        assertEquals(listOf(imported.id), catalog.listFonts().map { it.id })
        val failure = assertThrows(IllegalArgumentException::class.java) {
            catalog.registerCopiedFont(source, source.name, 1234L)
        }
        assertEquals("fontDirectory", failure.message)
        assertEquals(listOf(GROUP), remote.groups)
    }

    @Test
    fun packageReadyOpensTheFontCatalogForFirstInstallAndSupplementEvenIfFirstOpenFails() {
        val remote = RemotePreferences().apply { configureTypeface() }
        val events = mutableListOf<String>()
        DpisLog.setAppLogSink { _, message ->
            if (message?.startsWith("hooks installed (") == true) events += "first install completed"
        }
        val runtime = ModernRuntime(
            ModernHookBackend(remote.api),
            remote::openConfigStore,
            openFontLibrary = {
                events += "font open"
                remote.available = events.size != 1
                ModernHookEntry.openFontLibrary(remote.api)
            },
        )
        assertTrue(remote.groups.isEmpty())
        runtime.onPackageReady(packageReady())

        assertEquals(
            listOf("font open", "first install completed", "font open", "font open"),
            events,
        )
        assertEquals(List(4) { GROUP }, remote.groups)
    }

    @Test
    fun packageReadySkipsFontCatalogForDisabledTarget() {
        val remote = RemotePreferences().apply { configureTypeface(enabled = false) }
        val runtime = ModernRuntime(
            ModernHookBackend(remote.api), remote::openConfigStore,
            openFontLibrary = { ModernHookEntry.openFontLibrary(remote.api) },
        )

        runtime.onPackageReady(packageReady())

        assertEquals(listOf(GROUP), remote.groups)
    }

    @Test
    fun packageReadyReplayUsesTheFontOpenerAndContinuesAfterItsFailure() {
        val remote = RemotePreferences().apply { configureTypeface() }
        val backend = ModernHookBackend(remote.api)
        val coordinator = RuntimeCoordinator()
        val configuration = RuntimeConfiguration(backend, remote::openConfigStore)
        val events = mutableListOf<String>()
        val diagnostics = RuntimeInstallLog(backend) { message ->
            if (message.startsWith("package-ready hot reload replay enter")) events += "replay entered"
            if (message.startsWith("hot reload old generation hooks processed")) events += "replay completed"
        }
        val openFontLibrary = {
            events += "font open"
            remote.available = false
            try {
                ModernHookEntry.openFontLibrary(remote.api)
            } finally {
                remote.available = true
            }
        }
        val reload = ModernReloadSession(
            backend, coordinator, configuration,
            RuntimeHookInstallation(backend, coordinator, configuration, diagnostics, remote::openConfigStore, openFontLibrary),
            PackageReadySupplements(backend, coordinator, diagnostics, openFontLibrary),
            diagnostics,
        )
        val reloadParam = proxy<XposedModuleInterface.HotReloadedParam> { name, _ ->
            when (name) {
                "getSavedInstanceState" -> arrayOf(PACKAGE, PACKAGE, javaClass.classLoader)
                else -> error("Unexpected reload call: $name")
            }
        }
        reload.onHotReloaded(reloadParam, emptyList()) {}

        assertEquals(
            listOf("replay entered", "font open", "font open", "replay completed"),
            events.dropWhile { it != "replay entered" },
        )
    }

    private fun packageReady() = proxy<XposedModuleInterface.PackageReadyParam> { name, _ ->
        when (name) {
            "getPackageName" -> PACKAGE
            "getClassLoader" -> javaClass.classLoader
            "getApplicationInfo" -> ApplicationInfo().apply { packageName = PACKAGE }
            else -> error("Unexpected package-ready call: $name")
        }
    }

    private class RemotePreferences {
        var available = true
        var preferences: SharedPreferences = FakePrefs()
        val groups = mutableListOf<String>()
        val api = proxy<XposedInterface> { name, args ->
            when (name) {
                "getApiVersion" -> 102
                "getRemotePreferences" -> {
                    groups += args.single() as String
                    check(available) { "preferences temporarily unavailable" }
                    preferences
                }
                "log" -> null
                else -> error("Unexpected framework call: $name")
            }
        }

        fun openConfigStore() = ModernHookEntry.openConfigStore(api)

        fun configureTypeface(enabled: Boolean = true) = DpisConfigStore(preferences).apply {
            setTargetTypefaceId(PACKAGE, "dpis_test_typeface")
            setTargetDpisEnabled(PACKAGE, enabled)
        }
    }

    private companion object {
        const val OWNER_USER = 10
        const val PACKAGE = "com.example.modern.config"
        const val GROUP = "dpi_config"

        inline fun <reified T> proxy(crossinline call: (String, Array<out Any?>) -> Any?): T =
            Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, args ->
                call(method.name, args.orEmpty())
            } as T
    }
}
