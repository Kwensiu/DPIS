package io.github.kwensiu.dpis.about

import io.github.kwensiu.dpis.BuildConfig
import io.github.kwensiu.dpis.R
import io.github.kwensiu.dpis.SourceSmokeTestPaths

import org.junit.Assert.assertTrue
import org.junit.Test
import io.github.kwensiu.dpis.updates.ui.UpdateAvailableDialog
import io.github.kwensiu.dpis.updates.ui.UpdateDownloadCoordinator

class AboutActivitySourceSmokeTest {
    @Test
    fun aboutActivityWiresOpenSourceLicenseEntryToDedicatedPage() {
        val source = read("src/main/java/io/github/kwensiu/dpis/about/AboutActivity.kt")
        val content = read("src/main/java/io/github/kwensiu/dpis/about/ui/AboutContent.kt")

        source.assertContainsAll(
            "installAbout(",
            "Intent().setClass(this, OpenSourceLicenseActivity::class.java)",
        )
        content.assertContainsAll(
            "R.string.open_source_license",
            "R.string.open_source_license_settings_description",
        )
    }

    @Test
    fun aboutActivityUpdateFlowUsesSharedDownloadCoordinatorAndHttpsOnly() {
        val source = read("src/main/java/io/github/kwensiu/dpis/about/AboutActivity.kt")
        val dialogSource = read("src/main/java/io/github/kwensiu/dpis/updates/ui/UpdateAvailableDialog.kt")
        val textInteropSource = read("src/main/java/io/github/kwensiu/dpis/ui/interop/AndroidTextInterop.kt")
        val manifestFetcherSource = read("src/main/java/io/github/kwensiu/dpis/updates/UpdateManifestFetcher.java")

        source.assertContainsAll(
            "updateCheckCoordinator.checkForUpdates(forceShow)",
            "StartupUpdateCheckCoordinator(",
            "updatePromptDialogCoordinator::showUpdateAvailableDialog",
            "updatePromptDialogCoordinator = UpdatePromptDialogCoordinator(",
            "UpdatePromptRequest.from(manifest)",
            "ViewModelProvider(this)[AboutUpdatePromptState::class.java]",
            "showPendingUpdatePrompt()",
        )
        source.assertNotContainsAll(
            "ReleaseNotesMarkdownLite.format(",
            "UpdateAvailableDialog.create(",
            "private fun loadReleaseNotes(",
            "private fun executeApkDownload(",
            "private fun verifyDownloadedApk(",
            "private fun fetchUpdateManifest(",
            "private fun formatBytes(",
            "private fun compareSemVer(",
        )
        manifestFetcherSource.assertContainsAll("final class UpdateManifestFetcher")
        dialogSource.assertContainsAll(
            "class DialogHandle",
            "toReleaseNotesAnnotatedString()",
            "AnimatedVisibility(expanded)",
            "verticalScroll(rememberScrollState())",
            "DialogChrome.SurfacePadding",
            "Spacer(Modifier.height(18.dp))",
            "RoundedCornerShape(16.dp)",
        )
        textInteropSource.assertContainsAll("LinkAnnotation.Url(span.url)")
    }

    @Test
    fun aboutActivityDoesNotApplyLocalApkSignatureGate() {
        val source = read("src/main/java/io/github/kwensiu/dpis/about/AboutActivity.kt")
        val coordinatorSource =
            read("src/main/java/io/github/kwensiu/dpis/updates/ui/UpdateDownloadCoordinator.kt")
        val packageHandlerSource = read("src/main/java/io/github/kwensiu/dpis/updates/ui/StartupUpdatePackageHandler.kt")

        source.assertNotContainsAll("extractSigningFingerprints", "about_update_download_untrusted")
        coordinatorSource.assertNotContainsAll("verifyDownloadedApk(", "UntrustedUpdateException")
        packageHandlerSource.assertNotContainsAll("verifyDownloadedApk(", "extractSigningFingerprints")
    }

    @Test
    fun aboutActivityTracksDownloadStateForCoordinatorCancelFlow() {
        read("src/main/java/io/github/kwensiu/dpis/about/AboutActivity.kt").apply {
            assertContainsAll(
                "@Volatile private var updateDownloadInProgress = false",
                "@Volatile private var updateDownloadCancelRequested = false",
                "UpdateCoordinator.State(",
                "updateDownloadInProgress,",
                "updateDownloadCancelRequested,",
            )
            assertNotContainsAll("UpdateCoordinator.State.empty()")
        }
    }

    @Test
    fun manifestDeclaresOpenSourceLicenseActivity() {
        read("src/main/AndroidManifest.xml").assertContainsAll(
            "android:name=\".about.OpenSourceLicenseActivity\"",
        )
    }

    @Test
    fun aboutComposePageUsesSharedThemeAndSemanticActions() {
        val content = read("src/main/java/io/github/kwensiu/dpis/about/ui/AboutContent.kt")
        val source = read("src/main/java/io/github/kwensiu/dpis/about/AboutActivity.kt")

        content.assertContainsAll(
            "package io.github.kwensiu.dpis.about.ui",
            "fun AboutContent(", "SecondaryPageScaffold(", "SegmentedListItem(",
            "verticalAlignment = Alignment.CenterVertically", "dpisSegmentedShapes(index, total)",
            "item {", "rememberClickAction", "showDebugUpdateEntry", "AboutContentPreview",
        )
        source.assertContainsAll("BuildConfig.DEBUG")
        source.assertNotContainsAll("setContentView(R.layout.activity_about)")
    }

    private fun read(relativePath: String) = SourceSmokeTestPaths.read(relativePath)

    private fun String.assertContainsAll(vararg needles: String) {
        needles.forEach { assertTrue("Missing $it", contains(it)) }
    }

    private fun String.assertNotContainsAll(vararg needles: String) {
        needles.forEach { assertTrue("Unexpected $it", !contains(it)) }
    }
}
