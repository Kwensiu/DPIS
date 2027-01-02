package io.github.kwensiu.dpis.settings.ui

import android.view.ViewTreeObserver
import androidx.compose.foundation.ScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.findViewTreeViewModelStoreOwner
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch

/** A language change can recreate the Activity without restoring the workspace composition. */
internal class LanguageRowAnchor : ViewModel() {
    private var pending: Position? = null

    private data class Position(val top: Int, val viewport: Int)

    inner class Page {
        var top: Int? = null
        private var target: Position? = null
        private var waitedForInsets = false

        fun saveForRecreation(viewport: Int) {
            pending = top?.let { Position(it, viewport) }
        }

        fun beginRestore(): Boolean {
            target = pending
            pending = null
            return target != null
        }

        /** Null defers drawing for one layout pass, not indefinitely if the window resized. */
        fun correction(viewport: Int): Int? {
            val position = target ?: return 0
            if (!waitedForInsets && (top == null || viewport != position.viewport)) {
                waitedForInsets = true
                return null
            }
            target = null
            return top?.minus(position.top) ?: 0
        }
    }
}

@Composable
internal fun rememberLanguageRowAnchor(scrollState: ScrollState): LanguageRowAnchor.Page {
    val view = LocalView.current
    val page = remember(view) {
        val owner = checkNotNull(view.findViewTreeViewModelStoreOwner())
        ViewModelProvider(owner)[LanguageRowAnchor::class.java].Page()
    }
    val scope = rememberCoroutineScope()
    DisposableEffect(view, page, scrollState) {
        if (!page.beginRestore()) return@DisposableEffect onDispose {}
        // Compose can report the new insets a layout before Scaffold applies them. Only a
        // window pre-draw callback can withhold that intermediate frame during recreation.
        val observer = view.viewTreeObserver
        val listener = object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                val delta = page.correction(scrollState.viewportSize) ?: return false
                observer.removeOnPreDrawListener(this)
                if (delta == 0 || scrollState.isScrollInProgress) return true
                // Draw only after the column has placed the row at the corrected scroll offset.
                scope.launch(start = CoroutineStart.UNDISPATCHED) {
                    scrollState.scrollTo(scrollState.value + delta)
                }
                return false
            }
        }
        observer.addOnPreDrawListener(listener)
        onDispose {
            if (observer.isAlive) observer.removeOnPreDrawListener(listener)
        }
    }
    return page
}
