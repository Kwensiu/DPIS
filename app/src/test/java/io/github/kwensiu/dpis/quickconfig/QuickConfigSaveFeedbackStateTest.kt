package io.github.kwensiu.dpis.quickconfig

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QuickConfigSaveFeedbackStateTest {
    @Test
    fun laterSaveKeepsFeedbackVisibleWhenEarlierTimerExpires() {
        val state = QuickConfigSaveFeedbackState()
        val firstSave = state.onSaved()
        val secondSave = state.onSaved()

        assertFalse(state.expire(firstSave))
        assertTrue(state.isVisible)
        assertTrue(state.expire(secondSave))
        assertFalse(state.isVisible)
    }
}
