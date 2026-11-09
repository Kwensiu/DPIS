package com.dpis.module.runtime.resources

import com.dpis.module.viewport.ViewportOverride

object ResourcesImplResultSelector {
    enum class Source {
        WINDOW_LIKE_BORROW,
        APP_PROCESS_WINDOW_METRICS,
        PUBLISHED_RECORD,
        INSET_CONTENT,
        TRUSTED_DISPLAY,
        DERIVED,
    }

    data class Selection(
        val result: ViewportOverride.Result?,
        val source: Source,
    )

    /**
     * [insetContent] outranks both [publishedRecord] and [trustedDisplay]: a
     * callback that carries the content height of the display must be projected
     * from those pixels. A record or display result derived from max bounds
     * describes a taller rectangle than the caller's DisplayMetrics, which would
     * leave the Configuration and the metrics on two different rectangles.
     */
    fun select(
        windowLikeBorrow: ViewportOverride.Result?,
        appProcessWindowMetrics: ViewportOverride.Result?,
        publishedRecord: ViewportOverride.Result?,
        trustedDisplay: ViewportOverride.Result?,
        insetContent: ViewportOverride.Result? = null,
        deriveFallback: () -> ViewportOverride.Result?,
    ): Selection = when {
        windowLikeBorrow != null -> Selection(windowLikeBorrow, Source.WINDOW_LIKE_BORROW)
        appProcessWindowMetrics != null ->
            Selection(appProcessWindowMetrics, Source.APP_PROCESS_WINDOW_METRICS)
        insetContent != null -> Selection(insetContent, Source.INSET_CONTENT)
        publishedRecord != null -> Selection(publishedRecord, Source.PUBLISHED_RECORD)
        trustedDisplay != null -> Selection(trustedDisplay, Source.TRUSTED_DISPLAY)
        else -> Selection(deriveFallback(), Source.DERIVED)
    }
}
