package io.github.kwensiu.dpis.quirks

import org.junit.Assert.assertEquals
import org.junit.Test

class WechatDpiPropertySyncerTest {
    @Test
    fun clearingDpiTargetsOnlyTheRequestedAndroidUser() {
        assertEquals(
            "setprop 'debug.dpis.wechat.dpi.0.c5fe9776' '0'; " +
                    "setprop 'persist.debug.dpis.wechat.dpi.0.c5fe9776' '0' || true",
            WechatDpiPropertySyncer.buildDpiCommand("com.tencent.mm", null, 0),
        )
        assertEquals(
            "setprop 'debug.dpis.wechat.dpi.999.c5fe9776' '0'; " +
                    "setprop 'persist.debug.dpis.wechat.dpi.999.c5fe9776' '0' || true",
            WechatDpiPropertySyncer.buildDpiCommand("com.tencent.mm", null, 999),
        )
    }

}
