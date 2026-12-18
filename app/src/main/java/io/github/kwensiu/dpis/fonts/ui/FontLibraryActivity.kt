package io.github.kwensiu.dpis.fonts.ui

import android.content.Intent
import android.os.Bundle
import androidx.activity.result.contract.ActivityResultContracts
import io.github.kwensiu.dpis.settings.LocalizedActivity

class FontLibraryActivity : LocalizedActivity() {
    private lateinit var session: FontLibrarySession
    private val activityResultLaunchers = listOf(
        FontLibrarySession.REQUEST_IMPORT_FONT,
        FontLibrarySession.REQUEST_EXPORT_FONT_LIBRARY,
        FontLibrarySession.REQUEST_IMPORT_FONT_LIBRARY,
    ).associateWith { requestCode ->
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            session.onActivityResult(requestCode, result.resultCode, result.data)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        session = FontLibrarySession(
            this,
            ::launchActivityForResult,
            ::openFontDetails,
            FontLibraryRuntimeCoordinator(this),
        )
        session.start()
        installFontLibrary(
            session.presentation,
            session::openFontImportPicker,
            session::openFontLibraryExportPicker,
            session::openFontLibraryImportPicker,
            session::openFontDetails,
            session::onNameSubmit,
            session::onLargeConfirm,
            session::onRepairConfirm,
        )
    }

    override fun onResume() {
        super.onResume()
        session.onResume()
    }

    private fun launchActivityForResult(intent: Intent, requestCode: Int) {
        activityResultLaunchers.getValue(requestCode).launch(intent)
    }


    private fun openFontDetails(fontId: String) {
        startActivity(
            Intent(this, FontDetailActivity::class.java)
                .putExtra(FontDetailActivity.EXTRA_FONT_ID, fontId),
        )
    }
}
