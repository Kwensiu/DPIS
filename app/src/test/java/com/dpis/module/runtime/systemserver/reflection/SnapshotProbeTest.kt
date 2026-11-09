package com.dpis.module.runtime.systemserver.reflection

import android.graphics.Rect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class SnapshotProbeTest {
    @Test
    fun readsTaskBoundsFromActivityWindowInfoLikeArgument() {
        val bounds = Rect().apply {
            left = 104
            top = 274
            right = 1184
            bottom = 2194
        }

        val result = SnapshotProbe.windowBounds(
            null,
            listOf(ActivityWindowInfoLike(bounds)),
        )

        assertNotNull(result)
        assertEquals(bounds.left, result?.left)
        assertEquals(bounds.top, result?.top)
        assertEquals(bounds.right, result?.right)
        assertEquals(bounds.bottom, result?.bottom)
    }

}

class ActivityWindowInfoLike(
    @JvmField val taskBounds: Rect,
)
