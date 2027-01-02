package io.github.kwensiu.dpis.diagnostics

/** A failed launch has no activity result to clear the selection. */
internal class DiagnosticSavePicker<T : Any>(
    private val requestCode: Int,
    restored: T? = null,
    private val launchPicker: (T) -> Boolean,
) {
    var pending: T? = restored
        private set

    fun launch(selection: T) {
        // An outstanding result belongs to the original selection, even after recreation.
        if (pending != null) return
        pending = selection
        if (!launchPicker(selection)) pending = null
    }

    fun handleResult(requestCode: Int, onResult: (T?) -> Unit): Boolean {
        if (requestCode != this.requestCode) return false
        val selected = pending
        pending = null
        onResult(selected)
        return true
    }
}
