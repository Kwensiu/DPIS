package io.github.kwensiu.dpis.quickconfig.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QuickConfigProcessActionDialogTest {
    @Test
    fun dismissalCancelsOnce() {
        var cancellations = 0
        val dialog = QuickConfigDialog.ProcessAction(
            actionLabel = "Stop",
            appLabel = "App",
            onConfirm = {},
            onCancel = { cancellations++ },
        )

        dialog.cancel()
        dialog.cancel()

        assertEquals(1, cancellations)
    }

    @Test
    fun confirmationSettlesBeforeDismissalAndDoesNotCancel() {
        var cancellations = 0
        val dialog = QuickConfigDialog.ProcessAction(
            actionLabel = "Stop",
            appLabel = "App",
            onConfirm = {},
            onCancel = { cancellations++ },
        )

        assertTrue(dialog.markConfirmed())
        dialog.cancel()

        assertFalse(dialog.markConfirmed())
        assertEquals(0, cancellations)
    }
}
