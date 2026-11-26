package com.dpis.module.runtime.lifecycle

import com.dpis.module.DpisApplication
import com.dpis.module.SourceSmokeTestPaths

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LegacySelfActivationTest {
    @Test
    fun otherPackageDoesNotMarkCurrentAppProcessActivated() {
        DpisApplication.clearXposedSelfLoadedForTest()

        LegacySelfActivation.markIfSelfPackage(
            "com.example.target",
            javaClass.classLoader,
            "test",
        ) { error("An unrelated package must not request constructor registration") }

        assertFalse(DpisApplication.isXposedSelfLoaded())
    }

    @Test
    fun selfPackageRouteKeepsConstructorHookWiring() {
        val source = SourceSmokeTestPaths.read(
            "src/legacy/java/com/dpis/module/runtime/lifecycle/LegacySelfActivation.kt",
        )

        // Reflection/Xposed constructor wiring cannot be executed by the JVM test harness.
        assertTrue(source.contains("registration.constructors(applicationClass"))
    }
}
