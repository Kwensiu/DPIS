package com.dpis.module.root

/** SQL selection for the user-qualified LSPosed scope layouts DPIS supports. */
internal object LsposedScopeQuery {
    fun build(scope: Set<String>, modules: Set<String>, modulesState: Set<String>): String? {
        if (scope.containsAll(setOf("module_pkg_name", "app_pkg_name", "user_id")) &&
            modulesState.containsAll(setOf("module_pkg_name", "user_id", "enabled"))
        ) {
            return """
                SELECT scope.app_pkg_name
                FROM scope JOIN modules_state
                    ON modules_state.module_pkg_name = scope.module_pkg_name
                    AND modules_state.user_id = scope.user_id
                WHERE scope.module_pkg_name = ? AND scope.user_id = ? AND modules_state.enabled = 1
                ORDER BY scope.app_pkg_name
            """.trimIndent()
        }
        if (scope.containsAll(setOf("module_pkg_name", "app_pkg_name", "user_id", "enabled")) &&
            modules.containsAll(setOf("module_pkg_name", "user_id", "enabled"))
        ) {
            return """
                SELECT scope.app_pkg_name
                FROM scope JOIN modules
                    ON modules.module_pkg_name = scope.module_pkg_name
                    AND modules.user_id = scope.user_id
                WHERE scope.module_pkg_name = ? AND scope.user_id = ?
                    AND scope.enabled = 1 AND modules.enabled = 1
                ORDER BY scope.app_pkg_name
            """.trimIndent()
        }
        if (scope.containsAll(setOf("mid", "app_pkg_name", "user_id")) &&
            modules.containsAll(setOf("mid", "module_pkg_name", "enabled"))
        ) {
            return """
                SELECT scope.app_pkg_name
                FROM scope JOIN modules ON scope.mid = modules.mid
                WHERE modules.module_pkg_name = ? AND modules.enabled = 1 AND scope.user_id = ?
                ORDER BY scope.app_pkg_name
            """.trimIndent()
        }
        return null
    }
}
