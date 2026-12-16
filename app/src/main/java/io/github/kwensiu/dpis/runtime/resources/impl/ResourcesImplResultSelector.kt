package io.github.kwensiu.dpis.runtime.resources.impl

import io.github.kwensiu.dpis.viewport.ViewportOverride

object ResourcesImplResultSelector {
    enum class Source {
        WINDOW_LIKE_BORROW,
        APP_PROCESS_WINDOW_METRICS,
        PUBLISHED_RECORD,
        INSET_CONTENT,
        TRUSTED_DISPLAY,
        CONFLICT,
        DERIVED,
    }

    data class Selection(
        val result: ViewportOverride.Result?,
        val source: Source,
    )

    /**
     * All non-null candidates must agree on the projected result. Source
     * precedence is used only to choose a canonical source when results match.
     */
    fun select(
        windowLikeBorrow: ViewportOverride.Result?,
        appProcessWindowMetrics: ViewportOverride.Result?,
        publishedRecord: ViewportOverride.Result?,
        trustedDisplay: ViewportOverride.Result?,
        insetContent: ViewportOverride.Result? = null,
        deriveFallback: () -> ViewportOverride.Result?,
    ): Selection {
        val candidates = listOfNotNull(
            windowLikeBorrow?.let { Source.WINDOW_LIKE_BORROW to it },
            appProcessWindowMetrics?.let { Source.APP_PROCESS_WINDOW_METRICS to it },
            insetContent?.let { Source.INSET_CONTENT to it },
            publishedRecord?.let { Source.PUBLISHED_RECORD to it },
            trustedDisplay?.let { Source.TRUSTED_DISPLAY to it },
        )
        if (candidates.isEmpty()) return Selection(deriveFallback(), Source.DERIVED)
        val canonicalResult = candidates.first().second
        if (candidates.any { !sameResult(it.second, canonicalResult) }) {
            return Selection(null, Source.CONFLICT)
        }
        val canonical = candidates.first { sameResult(it.second, canonicalResult) }
        return Selection(canonical.second, canonical.first)
    }

    private fun sameResult(left: ViewportOverride.Result, right: ViewportOverride.Result): Boolean =
        left.widthDp == right.widthDp &&
                left.heightDp == right.heightDp &&
                left.smallestWidthDp == right.smallestWidthDp &&
                left.densityDpi == right.densityDpi
}
