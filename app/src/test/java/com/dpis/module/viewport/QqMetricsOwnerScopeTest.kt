package com.dpis.module.viewport

import com.dpis.module.viewport.platform.resources.QqMetricsOwnerScope
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QqMetricsOwnerScopeTest {
    @Test
    fun nestedManagerCallsRestoreTheOuterScope() {
        assertFalse(QqMetricsOwnerScope.isActive())

        QqMetricsOwnerScope.around {
            assertTrue(QqMetricsOwnerScope.isActive())
            QqMetricsOwnerScope.around { assertTrue(QqMetricsOwnerScope.isActive()) }
            assertTrue(QqMetricsOwnerScope.isActive())
        }

        assertFalse(QqMetricsOwnerScope.isActive())
    }

    @Test
    fun failedManagerCallDoesNotLeakScopeToLaterReads() {
        runCatching {
            QqMetricsOwnerScope.around {
                assertTrue(QqMetricsOwnerScope.isActive())
                error("manager failure")
            }
        }

        assertFalse(QqMetricsOwnerScope.isActive())
    }
}
