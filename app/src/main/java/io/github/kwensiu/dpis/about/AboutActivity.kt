package io.github.kwensiu.dpis.about

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.core.net.toUri
import io.github.kwensiu.dpis.BuildConfig
import io.github.kwensiu.dpis.settings.LocalizedActivity
import io.github.kwensiu.dpis.R
import io.github.kwensiu.dpis.diagnostics.DiagnosticViewportConfigActivity
import io.github.kwensiu.dpis.about.ui.installAbout
import io.github.kwensiu.dpis.updates.GitHubReleaseNotesFetcher
import io.github.kwensiu.dpis.updates.ReleaseNotesCacheStore
import io.github.kwensiu.dpis.updates.ReleaseNotesController
import io.github.kwensiu.dpis.updates.StartupUpdateDownloadExecutor
import io.github.kwensiu.dpis.updates.StartupUpdateCheckCoordinator
import io.github.kwensiu.dpis.updates.StartupUpdateManifest
import io.github.kwensiu.dpis.updates.ui.StartupUpdatePackageHandler
import io.github.kwensiu.dpis.updates.ui.UpdateAvailableDialog
import io.github.kwensiu.dpis.updates.UpdateCoordinator
import io.github.kwensiu.dpis.updates.ui.UpdateDownloadCoordinator
import io.github.kwensiu.dpis.updates.ui.UpdatePromptDialogCoordinator
import io.github.kwensiu.dpis.updates.UpdatePromptRequest
import java.io.File
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

class AboutActivity : LocalizedActivity() {
    private val updateCoordinator = UpdateCoordinator()
    private val downloadExecutor = StartupUpdateDownloadExecutor(
        UPDATE_CONNECT_TIMEOUT_MS,
        UPDATE_READ_TIMEOUT_MS,
        DOWNLOAD_BUFFER_SIZE,
        DOWNLOAD_PROGRESS_UPDATE_INTERVAL_MS,
    )
    private val packageHandler = StartupUpdatePackageHandler(this)
    private val updateExecutor: ExecutorService = Executors.newSingleThreadExecutor()

    private lateinit var updateDownloadCoordinator: UpdateDownloadCoordinator
    private lateinit var updatePromptDialogCoordinator: UpdatePromptDialogCoordinator
    private lateinit var updateCheckCoordinator: StartupUpdateCheckCoordinator
    @Volatile private var lastUpdateCheckTimestampMs = 0L
    @Volatile private var lastUpdateCheckFailed = false
    @Volatile private var startupCheckInProgress = false
    @Volatile private var updateDownloadInProgress = false
    @Volatile private var updateDownloadCancelRequested = false

    private lateinit var updatePromptState: AboutUpdatePromptState

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        updatePromptState = ViewModelProvider(this)[AboutUpdatePromptState::class.java]

        updateDownloadCoordinator = UpdateDownloadCoordinator(
            createUpdateDownloadHost(),
            updateCoordinator,
            downloadExecutor,
            updateExecutor,
        )
        updatePromptDialogCoordinator = UpdatePromptDialogCoordinator(
            this,
            createUpdatePromptDialogHost(),
            ReleaseNotesController(
                ReleaseNotesCacheStore(this),
                updateExecutor,
                ::runOnUiThread,
                GitHubReleaseNotesFetcher::fetchByVersionName,
                System::currentTimeMillis,
                UPDATE_CONNECT_TIMEOUT_MS,
                UPDATE_READ_TIMEOUT_MS,
            ),
        )
        updateCheckCoordinator = StartupUpdateCheckCoordinator(
            createUpdateCheckHost(),
            updateCoordinator,
            UPDATE_CONNECT_TIMEOUT_MS,
            UPDATE_READ_TIMEOUT_MS,
        )

        installAbout(
            versionText = getString(
                R.string.about_version_format,
                BuildConfig.VERSION_NAME,
                BuildConfig.VERSION_CODE,
            ),
            showDebugUpdateEntry = BuildConfig.DEBUG,
            onCheckUpdates = { checkForUpdates(false) },
            onShowDebugUpdate = { checkForUpdates(true) },
            onOpenSource = { openUrl(getString(R.string.about_source_url)) },
            onOpenFeedback = { openUrl(getString(R.string.about_issues_url)) },
            onOpenLicenses = { startActivity(Intent().setClass(this, OpenSourceLicenseActivity::class.java)) },
            showDebugViewportConfigEntry = BuildConfig.DEBUG,
            onOpenDebugViewportConfig = {
                if (BuildConfig.DEBUG) {
                    startActivity(Intent().setClass(this, DiagnosticViewportConfigActivity::class.java))
                }
            },
        )

        showPendingUpdatePrompt()
    }

    override fun onDestroy() {
        if (::updateDownloadCoordinator.isInitialized) {
            updateDownloadCoordinator.shutdown()
        }
        super.onDestroy()
    }

    private fun checkForUpdates(forceShow: Boolean) {
        if (updateDownloadCoordinator.isDownloadInProgress) {
            showToast(R.string.about_update_download_in_progress)
            return
        }
        updateCheckCoordinator.checkForUpdates(forceShow)
    }

    private fun showPendingUpdatePrompt() {
        updatePromptState.pendingRequest?.let(updatePromptDialogCoordinator::showUpdateAvailableDialog)
    }

    private fun createUpdateDownloadHost() = object : UpdateDownloadCoordinator.Host {
        override val isActivityAlive: Boolean
            get() = !isFinishing && !isDestroyed

        override val context: Context
            get() = this@AboutActivity

        override fun runOnUiThread(runnable: Runnable?) {
            if (runnable == null) return
            this@AboutActivity.runOnUiThread(runnable)
        }

        override fun showToast(messageResId: Int) {
            this@AboutActivity.showToast(messageResId)
        }

        override fun onDownloadSuccess(targetFile: File?) {
            if (targetFile == null) return
            packageHandler.launchPackageInstaller(targetFile)
        }

        override fun buildUpdateCoordinatorState() = currentUpdateState()

        override fun applyDownloadState(state: UpdateCoordinator.State?) {
            state ?: return
            applyUpdateState(state)
        }
    }

    private fun createUpdateCheckHost() = object : StartupUpdateCheckCoordinator.Host {
        override fun isActivityAlive(): Boolean = !isFinishing && !isDestroyed

        override fun getManifestUrl(): String = getString(R.string.about_update_manifest_url)

        override fun executeBackground(runnable: Runnable) {
            updateExecutor.execute(runnable)
        }

        override fun runOnUiThread(runnable: Runnable) {
            this@AboutActivity.runOnUiThread(runnable)
        }

        override fun buildUpdateCoordinatorState() = currentUpdateState()

        override fun applyStartupCheckState(state: UpdateCoordinator.State) {
            applyUpdateState(state)
        }

        override fun getLocalVersionCode(): Int = BuildConfig.VERSION_CODE

        override fun getLocalVersionName(): String = BuildConfig.VERSION_NAME

        override fun onStartupUpdateCheckStarted() {
            showToast(R.string.about_update_checking)
        }

        override fun onStartupUpdateAvailable(manifest: StartupUpdateManifest) {
            if (isFinishing || isDestroyed) return
            updatePromptState.pendingRequest = UpdatePromptRequest.from(manifest)
            showPendingUpdatePrompt()
        }

        override fun onStartupUpdateUpToDate() {
            showToast(R.string.about_update_up_to_date)
        }

        override fun onStartupUpdateCheckFailed() {
            showToast(R.string.about_update_check_failed)
        }
    }

    private fun currentUpdateState() = UpdateCoordinator.State(
        lastUpdateCheckTimestampMs,
        lastUpdateCheckFailed,
        0,
        startupCheckInProgress,
        updateDownloadInProgress,
        updateDownloadCancelRequested,
    )

    private fun applyUpdateState(state: UpdateCoordinator.State) {
        lastUpdateCheckTimestampMs = state.lastUpdateCheckTimestampMs
        lastUpdateCheckFailed = state.lastUpdateCheckFailed
        startupCheckInProgress = state.startupCheckInProgress
        updateDownloadInProgress = state.downloadInProgress
        updateDownloadCancelRequested = state.downloadCancelRequested
    }

    private fun createUpdatePromptDialogHost() = object : UpdatePromptDialogCoordinator.Host {
        override fun markPromptedVersion(versionCode: Int) = Unit

        override fun isDownloadInProgress() = updateDownloadCoordinator.isDownloadInProgress

        override fun cancelActiveUpdateDownload() {
            updateDownloadCoordinator.cancelActiveDownload()
        }

        override fun startStartupUpdateDownload(
            targetVersionName: String,
            downloadUrl: String,
            dialogHandle: UpdateAvailableDialog.DialogHandle,
        ) {
            updateDownloadCoordinator.startDownload(targetVersionName, downloadUrl, dialogHandle)
        }

        override fun openUrl(url: String) {
            this@AboutActivity.openUrl(url)
        }

        override fun showToast(messageResId: Int) {
            this@AboutActivity.showToast(messageResId)
        }

        override fun onUpdatePromptDismissed() {
            if (!isChangingConfigurations) {
                updatePromptState.pendingRequest = null
            }
        }

        override fun finishActivity() {
            finish()
        }
    }

    private fun openUrl(url: String) {
        if (url.isBlank()) {
            showToast(R.string.about_link_open_failed)
            return
        }
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (_: android.content.ActivityNotFoundException) {
            showToast(R.string.about_link_open_failed)
        }
    }

    private fun showToast(messageResId: Int) {
        if (isFinishing || isDestroyed) return
        Toast.makeText(this, messageResId, Toast.LENGTH_SHORT).show()
    }

    private companion object {
        const val UPDATE_CONNECT_TIMEOUT_MS = 10_000
        const val UPDATE_READ_TIMEOUT_MS = 10_000
        const val DOWNLOAD_BUFFER_SIZE = 16 * 1024
        const val DOWNLOAD_PROGRESS_UPDATE_INTERVAL_MS = 180L
    }
}

/** Retains the user's open update decision across an About Activity recreation. */
internal class AboutUpdatePromptState : ViewModel() {
    var pendingRequest: UpdatePromptRequest? = null
}
