package io.github.kwensiu.dpis.fonts.ui

import android.os.Bundle
import io.github.kwensiu.dpis.settings.LocalizedActivity

class FontDetailActivity : LocalizedActivity() {
    private lateinit var session: FontDetailSession

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val extraId = intent.getStringExtra(EXTRA_FONT_ID)
        if (extraId.isNullOrBlank()) {
            finish()
            return
        }
        session = FontDetailSession(this, extraId, ::finish, FontLibraryRuntimeCoordinator(this))
        if (!session.start()) {
            return
        }
        installFontDetail(
            session.presentation,
            session::showFallbackExplanationDialog,
            session::promptRename,
            session::confirmDeleteForCurrentEntry,
            session::confirmClearAppTypefaceByPackage,
            session::onRenameSubmit,
            session::onFallbackRetry,
            session::onDeleteConfirm,
            session::onRestoreConfirm,
        )
    }

    override fun onResume() {
        super.onResume()
        if (::session.isInitialized) {
            session.onResume()
        }
    }

    companion object {
        const val EXTRA_FONT_ID = "io.github.kwensiu.dpis.fonts.extra.FONT_ID"
    }
}
