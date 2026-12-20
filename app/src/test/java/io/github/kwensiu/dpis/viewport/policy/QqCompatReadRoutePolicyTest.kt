package io.github.kwensiu.dpis.viewport.policy

import io.github.kwensiu.dpis.viewport.ViewportApplyMode
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QqCompatReadRoutePolicyTest {
    @Test
    fun suppressesOnlyQqCompatViewportReadRoute() {
        assertTrue(
            QqCompatReadRoutePolicy.suppressViewportRead(
                QqCompatReadRoutePolicy.QQ_PACKAGE,
                ViewportApplyMode.COMPAT,
            ),
        )
        assertFalse(
            QqCompatReadRoutePolicy.suppressViewportRead(
                QqCompatReadRoutePolicy.QQ_PACKAGE,
                ViewportApplyMode.SYSTEM,
            ),
        )
        assertFalse(
            QqCompatReadRoutePolicy.suppressViewportRead(
                "com.example.other",
                ViewportApplyMode.COMPAT,
            ),
        )
    }
}
