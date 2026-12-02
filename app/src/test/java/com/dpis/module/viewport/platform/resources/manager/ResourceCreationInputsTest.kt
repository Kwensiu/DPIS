package com.dpis.module.viewport.platform.resources.manager

import android.content.res.Configuration
import android.content.res.Resources
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ResourceCreationInputsTest {
    @Test
    fun unscopedResourcesGetterIsNotASeedCandidate() {
        assertFalse(candidate("unscopedResources"))
    }

    @Test
    fun configurationResourcesGetterKeepsAnExplicitIdentity() {
        assertTrue(candidate("configurationResources"))
    }

    @Test
    fun stableCreationNameRemainsASeedCandidate() {
        assertTrue(candidate("createResources"))
    }

    private fun candidate(name: String): Boolean =
        ResourceCreationInputs.isResourceCreationHookCandidate(
            Fixture::class.java.getDeclaredMethod(name, *parameterTypes(name)),
        )

    private fun parameterTypes(name: String): Array<Class<*>> =
        if (name == "configurationResources") arrayOf(Configuration::class.java) else emptyArray()

    private class Fixture {
        @Suppress("UNUSED_PARAMETER")
        fun configurationResources(configuration: Configuration): Resources = TODO()

        fun createResources(): Resources = TODO()

        fun unscopedResources(): Resources = TODO()
    }
}
