package io.github.kwensiu.dpis.about

import io.github.kwensiu.dpis.R
import io.github.kwensiu.dpis.SourceSmokeTestPaths

import org.junit.Assert.assertTrue
import org.junit.Test

class OpenSourceLicenseActivityParsingTest {
    @Test
    fun licensePageIncludesDpisProjectLicense() {
        val source = read("src/main/java/io/github/kwensiu/dpis/about/ui/OpenSourceLicenseItems.kt")
        val catalog = read("src/main/java/io/github/kwensiu/dpis/about/OpenSourceLicenseCatalog.kt")
        val strings = read("src/main/res/values/strings.xml")

        assertTrue(source.contains("createProjectLicenseItem("))
        assertTrue(source.contains("R.raw.gpl_3_0"))
        assertTrue(source.contains("OpenSourceLicenseCatalog.parseLibraryItems("))
        assertTrue(catalog.contains("fun parseLibraryItems("))
        assertTrue(strings.contains("open_source_license_project_summary"))
        assertTrue(strings.contains("GPL-3.0-or-later"))
    }

    @Test
    fun licenseComposePageUsesLazyListAndPreview() {
        val content = read("src/main/java/io/github/kwensiu/dpis/about/ui/OpenSourceLicenseContent.kt")

        assertTrue(content.contains("fun OpenSourceLicenseContent("))
        assertTrue(content.contains("produceLibraries(R.raw.aboutlibraries)"))
        assertTrue(content.contains("OpenSourceLicenseItems.fromLibrary("))
        assertTrue(content.contains("items("))
        assertTrue(content.contains("SecondaryPageScaffold("))
        assertTrue(content.contains("SegmentedListItem("))
        assertTrue(content.contains("rememberClickAction"))
        assertTrue(content.contains("OpenSourceLicenseContentPreview"))
        assertTrue(content.contains("LicenseDetailDialog("))
        assertTrue(content.contains("onOpenUrl"))
        assertTrue(content.contains("OpenSourceLicenseItems.load("))
        assertTrue(!content.contains("LibrariesContainer"))
        assertTrue(!content.contains("onItemSelected"))
    }

    @Test
    fun licenseDetailDialogUsesComposeModalState() {
        val activity = read("src/main/java/io/github/kwensiu/dpis/about/OpenSourceLicenseActivity.kt")
        val content = read("src/main/java/io/github/kwensiu/dpis/about/ui/OpenSourceLicenseContent.kt")
        val dialog = read("src/main/java/io/github/kwensiu/dpis/about/ui/LicenseDetailDialog.kt")
        val wear = read("src/main/java/io/github/kwensiu/dpis/ui/wear/WearSecondaryPages.kt")

        assertTrue(!activity.contains("LicenseDetailDialog.show("))
        assertTrue(activity.contains("installOpenSourceLicenses("))
        assertTrue(activity.contains("::openUrl"))
        assertTrue(content.contains("var selectedItem by remember"))
        assertTrue(wear.contains("var selectedItem by remember"))
        assertTrue(wear.contains("LicenseDetailDialog("))
        assertTrue(dialog.contains("ModalDialog(onDismissRequest = onDismiss)"))
        assertTrue(dialog.contains("verticalScroll(rememberScrollState())"))
        assertTrue(dialog.contains("DialogColumn("))
        assertTrue(!dialog.contains("MaterialAlertDialogBuilder"))
        assertTrue(!dialog.contains("DialogWindowSizer"))
    }

    @Test
    fun notFoundPathShowsMissingThirdPartyLicenseIndicator() {
        val source = read("src/main/java/io/github/kwensiu/dpis/about/ui/OpenSourceLicenseItems.kt")
            .replace("\r\n", "\n")
        val notFoundCatch = source.indexOf("} catch (_: Resources.NotFoundException) {")
        val throwableCatch = source.indexOf("} catch (_: Throwable) {", notFoundCatch)

        assertTrue(notFoundCatch >= 0)
        assertTrue(throwableCatch > notFoundCatch)

        val notFoundBranch = source.substring(notFoundCatch, throwableCatch)
        assertTrue(notFoundBranch.contains("project"))
        assertTrue(notFoundBranch.contains("R.string.open_source_license_empty"))
        assertTrue(notFoundBranch.contains("listOf("))
    }

    private fun read(relativePath: String): String = SourceSmokeTestPaths.read(relativePath)
}
