package io.github.kwensiu.dpis.runtime.resources

import io.github.kwensiu.dpis.runtime.resources.FieldLookupCache

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class FieldLookupCacheTest {
    @Test
    fun confirmedMissingFieldDoesNotRepeatReflectiveSearch() {
        var lookups = 0
        val cache = FieldLookupCache("absent", declaredField = { type, name ->
            lookups += 1
            type.getDeclaredField(name)
        })

        assertNull(cache.get(Child::class.java))
        val coldLookups = lookups
        assertTrue(coldLookups > 0)
        repeat(1000) { assertNull(cache.get(Child::class.java)) }
        assertEquals(coldLookups, lookups)
    }

    @Test
    fun inheritedFieldIsAccessibleAndDoesNotRepeatLookup() {
        var lookups = 0
        val cache = FieldLookupCache("payload", declaredField = { type, name ->
            lookups += 1
            type.getDeclaredField(name)
        })
        val instance = Child()
        val field = cache.get(instance.javaClass)!!
        val coldLookups = lookups

        assertSame(instance.payload, field.get(instance))
        repeat(1000) { assertSame(field, cache.get(instance.javaClass)) }
        assertEquals(coldLookups, lookups)
    }

    @Test
    fun missingFieldInOneClassDoesNotHideAnotherClassesField() {
        val cache = FieldLookupCache("payload")

        assertNull(cache.get(Any::class.java))
        assertNotNull(cache.get(Parent::class.java))
    }

    @Test
    fun lookupFailureIsRetriedRatherThanRememberedAsMissing() {
        var denied = true
        val cache = FieldLookupCache("payload", declaredField = { type, name ->
            if (type == Parent::class.java && denied) {
                denied = false
                throw SecurityException("temporary lookup restriction")
            }
            type.getDeclaredField(name)
        })

        assertNull(cache.get(Parent::class.java))
        val instance = Parent()
        assertSame(instance.payload, cache.get(instance.javaClass)!!.get(instance))
    }

    @Test
    fun accessFailureIsRetriedRatherThanRememberedAsMissing() {
        var denied = true
        val cache = FieldLookupCache("payload", makeAccessible = { field ->
            if (denied) {
                denied = false
                throw SecurityException("temporary access restriction")
            }
            field.isAccessible = true
        })

        assertNull(cache.get(Parent::class.java))
        val instance = Parent()
        assertSame(instance.payload, cache.get(instance.javaClass)!!.get(instance))
    }

    @Test
    fun temporarySubclassFailureDoesNotPermanentlySelectAncestorField() {
        var denied = true
        val cache = FieldLookupCache("payload", declaredField = { type, name ->
            if (type == ShadowChild::class.java && denied) {
                denied = false
                throw SecurityException("temporary subclass restriction")
            }
            type.getDeclaredField(name)
        })

        assertEquals(ShadowParent::class.java, cache.get(ShadowChild::class.java)!!.declaringClass)
        assertEquals(ShadowChild::class.java, cache.get(ShadowChild::class.java)!!.declaringClass)
    }

    @Test
    fun clearAllowsMissingFieldsToBeLookedUpAgain() {
        var lookups = 0
        val cache = FieldLookupCache("absent", declaredField = { type, name ->
            lookups += 1
            type.getDeclaredField(name)
        })
        cache.get(Child::class.java)
        val coldLookups = lookups

        cache.clear()
        assertNull(cache.get(Child::class.java))
        assertTrue(lookups > coldLookups)
    }

    private open class Parent {
        val payload = Any()
    }

    private class Child : Parent()

    private open class ShadowParent {
        open val payload = Any()
    }

    private class ShadowChild : ShadowParent() {
        override val payload = Any()
    }
}
