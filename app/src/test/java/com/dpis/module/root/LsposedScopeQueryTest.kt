package com.dpis.module.root

import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LsposedScopeQueryTest {
    @Test
    fun lsposed221SchemaJoinsEnabledStateByModuleAndAndroidUser() {
        val query = requireNotNull(
            LsposedScopeQuery.build(
                setOf("module_pkg_name", "app_pkg_name", "user_id"),
                setOf("module_pkg_name", "apk_path"),
                setOf("module_pkg_name", "user_id", "enabled", "scope_request_blocked"),
            ),
        )

        assertTrue(query.contains("modules_state.module_pkg_name = scope.module_pkg_name"))
        assertTrue(query.contains("modules_state.user_id = scope.user_id"))
        assertTrue(query.contains("modules_state.enabled = 1"))
        assertTrue(query.contains("scope.user_id = ?"))
    }

    @Test
    fun inlineEnablementSchemaRemainsSupported() {
        val query = requireNotNull(
            LsposedScopeQuery.build(
                setOf("module_pkg_name", "app_pkg_name", "user_id", "enabled"),
                setOf("module_pkg_name", "user_id", "enabled"),
                emptySet(),
            ),
        )

        assertTrue(query.contains("modules.module_pkg_name = scope.module_pkg_name"))
        assertTrue(query.contains("modules.user_id = scope.user_id"))
        assertTrue(query.contains("scope.enabled = 1"))
        assertTrue(query.contains("modules.enabled = 1"))
    }

    @Test
    fun olderUserQualifiedSchemaRemainsSupported() {
        val query = requireNotNull(
            LsposedScopeQuery.build(
                setOf("mid", "app_pkg_name", "user_id"),
                setOf("mid", "module_pkg_name", "enabled"),
                emptySet(),
            ),
        )

        assertTrue(query.contains("scope.mid = modules.mid"))
        assertTrue(query.contains("scope.user_id = ?"))
    }

    @Test
    fun packageKeyedSchemaWithoutUserQualifiedEnablementIsRejected() {
        val scope = setOf("module_pkg_name", "app_pkg_name", "user_id")
        val modules = setOf("module_pkg_name", "apk_path")

        assertNull(LsposedScopeQuery.build(scope, modules, emptySet()))
        assertNull(LsposedScopeQuery.build(scope, modules, setOf("module_pkg_name", "enabled")))
    }

    @Test
    fun unsupportedOrNonUserQualifiedSchemaIsRejected() {
        assertNull(
            LsposedScopeQuery.build(
                setOf("module_pkg_name", "app_pkg_name"),
                setOf("module_pkg_name", "apk_path"),
                setOf("module_pkg_name", "user_id", "enabled"),
            ),
        )
    }
}
