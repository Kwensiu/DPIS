package io.github.kwensiu.dpis.runtime.lifecycle

import io.github.kwensiu.dpis.DpisApplication
import io.github.kwensiu.dpis.SourceSmokeTestPaths

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class XposedSelfActivationInstallerTest {
    @Test
    fun otherPackageDoesNotMarkCurrentAppProcessActivated() {
        DpisApplication.clearXposedSelfLoadedForTest()

        XposedSelfActivationInstaller.markIfSelfPackage(
            "com.example.target",
            javaClass.classLoader,
            "test",
        ) { error("An unrelated package must not request constructor registration") }

        assertFalse(DpisApplication.isXposedSelfLoaded())
    }

    @Test
    fun selfPackageRouteKeepsConstructorHookWiring() {
        val source = SourceSmokeTestPaths.read(
            "src/legacy/java/io/github/kwensiu/dpis/runtime/lifecycle/XposedSelfActivationInstaller.kt",
        )

        // Reflection/Xposed constructor wiring cannot be executed by the JVM test harness.
        assertTrue(source.contains("registration.constructors(applicationClass"))
    }
}
