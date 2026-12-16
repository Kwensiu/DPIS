package io.github.kwensiu.dpis.quickconfig

internal class QuickConfigSaveFeedbackState {
    private var generation = 0L

    var isVisible: Boolean = false
        private set

    fun onSaved(): Long {
        generation += 1
        isVisible = true
        return generation
    }

    fun expire(expectedGeneration: Long): Boolean {
        if (expectedGeneration != generation) return false
        isVisible = false
        return true
    }
}
