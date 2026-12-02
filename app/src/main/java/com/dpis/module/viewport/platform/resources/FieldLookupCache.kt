package com.dpis.module.viewport.platform.resources

import java.lang.reflect.Field
import java.util.concurrent.ConcurrentHashMap

internal class FieldLookupCache(
    private val fieldName: String,
    private val declaredField: (Class<*>, String) -> Field = { type, name ->
        type.getDeclaredField(
            name
        )
    },
    private val makeAccessible: (Field) -> Unit = { it.isAccessible = true },
) {
    private class Lookup(val field: Field?)

    private val lookups = ConcurrentHashMap<Class<*>, Lookup>()

    fun get(type: Class<*>): Field? {
        lookups[type]?.let { return it.field }
        var current: Class<*>? = type
        var retryRequired = false
        while (current != null) {
            val field = try {
                declaredField(current, fieldName)
            } catch (_: NoSuchFieldException) {
                null
            } catch (_: Throwable) {
                retryRequired = true
                null
            }
            if (field != null) {
                try {
                    makeAccessible(field)
                } catch (_: Throwable) {
                    return null
                }
                // An inaccessible subclass may hide this field; retry its lookup next time.
                if (!retryRequired) lookups.putIfAbsent(type, Lookup(field))
                return field
            }
            current = current.superclass
        }
        // Only a complete search containing stable misses proves the field is absent.
        if (!retryRequired) lookups.putIfAbsent(type, Lookup(null))
        return null
    }

    fun clear() {
        lookups.clear()
    }
}
