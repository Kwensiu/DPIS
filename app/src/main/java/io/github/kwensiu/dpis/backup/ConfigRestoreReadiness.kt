package io.github.kwensiu.dpis.backup

internal object ConfigRestoreReadiness {
    fun runIfReady(isReady: () -> Boolean, restore: () -> Unit): Boolean {
        if (!isReady()) return false
        restore()
        return true
    }
}
