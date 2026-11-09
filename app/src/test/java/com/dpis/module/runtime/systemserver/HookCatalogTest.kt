package com.dpis.module.runtime.systemserver

import com.dpis.module.runtime.systemserver.hook.HookCatalog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HookCatalogTest {
    @Test
    fun resolvesStableHookIdsToTheirEntry() {
        assertEquals(
            HookCatalog.ACTIVITY_START.entryName,
            HookCatalog.findByHookId("${HookCatalog.ACTIVITY_START.hookIdPrefix}_execute__noargs")?.entryName,
        )
        assertEquals(
            HookCatalog.LAUNCH_ACTIVITY_ITEM.entryName,
            HookCatalog.findByHookId("${HookCatalog.LAUNCH_ACTIVITY_ITEM.hookIdPrefix}_ctor__noargs")?.entryName,
        )
    }

    @Test
    fun rejectsUnrelatedHookIds() {
        assertNull(HookCatalog.findByHookId("app_hook_execute__noargs"))
    }
}
