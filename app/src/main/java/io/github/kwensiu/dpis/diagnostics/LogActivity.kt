package io.github.kwensiu.dpis.diagnostics

import android.os.Bundle
import androidx.activity.result.contract.ActivityResultContracts
import io.github.kwensiu.dpis.diagnostics.ui.LogActivitySession
import io.github.kwensiu.dpis.settings.LocalizedActivity

class LogActivity : LocalizedActivity() {
    private lateinit var session: LogActivitySession
    private val exportLogsLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            session.onExportPickerResult(result.resultCode, result.data)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        session = LogActivitySession(this)
        session.start()
    }

    override fun onResume() {
        super.onResume()
        session.onResume()
    }

    override fun onPause() {
        session.onPause()
        super.onPause()
    }

    override fun onDestroy() {
        session.onDestroy()
        super.onDestroy()
    }

    internal fun launchExportLogsPicker(intent: android.content.Intent) {
        exportLogsLauncher.launch(intent)
    }
}
