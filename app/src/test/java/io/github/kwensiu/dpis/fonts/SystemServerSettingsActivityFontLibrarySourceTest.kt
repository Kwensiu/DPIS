package io.github.kwensiu.dpis.fonts

import io.github.kwensiu.dpis.R
import io.github.kwensiu.dpis.SourceSmokeTestPaths

import org.junit.Assert.assertTrue
import org.junit.Test

class SystemServerSettingsActivityFontLibrarySourceTest {
    @Test
    fun settingsActivityWiresFontLibraryEntryToDedicatedPage() {
        val source = read("src/main/java/io/github/kwensiu/dpis/settings/ui/SettingsWorkspaceSession.kt")
        val content = read("src/main/java/io/github/kwensiu/dpis/settings/ui/SettingsWorkspaceContent.kt")
        val manifest = read("src/main/AndroidManifest.xml")
        val factory = read("src/main/java/io/github/kwensiu/dpis/fonts/library/store/LibraryStoreFactory.kt")
        val store = read("src/main/java/io/github/kwensiu/dpis/fonts/library/store/LibraryStore.kt")

        content.assertContainsAll("R.string.settings_font_library_label")
        source.assertContainsAll(
            "SecondaryDestination.FontLibrary",
        )
        source.assertNotContainsAll("showFontLibraryDialog", "REQUEST_IMPORT_FONT")
        manifest.assertContainsAll("android:name=\".fonts.ui.FontLibraryActivity\"")
        factory.assertContainsAll("/data/local/tmp", "File(context.filesDir, \"fonts\")")
        store.assertContainsAll(
            "\"dpis_\" + stagingFile.getName()",
            "publishFontFile",
            "chmod 644",
        )
    }

    @Test
    fun fontLibraryAndDetailActivitiesOwnTheirSeparateWorkflows() {
        val source = read("src/main/java/io/github/kwensiu/dpis/fonts/ui/FontLibrarySession.kt")
        val detail = read("src/main/java/io/github/kwensiu/dpis/fonts/ui/FontDetailSession.kt")
        val importMethod = source.substring(
            source.indexOf("private fun promptImportName(uri: Uri)"),
            source.indexOf("fun onNameSubmit(name: String)"),
        )

        source.assertContainsAll(
            "Intent.ACTION_OPEN_DOCUMENT",
            "font/ttf",
            "font/otf",
            "onOpenFontDetails(fontId)",
        )
        source.assertNotContainsAll("showFontDetails(")
        detail.assertContainsAll(
            "promptRename",
            "confirmDeleteForCurrentEntry",
            "findReferences",
            "configStore.configuredPackages",
            "configStore.getTargetTypefaceId(packageName)",
        )
        val tryIndex = importMethod.indexOf("try {")
        assertTrue(tryIndex >= 0)
        assertTrue(tryIndex < importMethod.indexOf("resolveDisplayName(uri)"))
        assertTrue(tryIndex < importMethod.indexOf("contentResolver.getType(uri)"))
        importMethod.assertContainsAll("catch (_: RuntimeException)")
    }

    @Test
    fun settingsLayoutContainsFontLibraryRow() {
        read("src/main/java/io/github/kwensiu/dpis/settings/ui/SettingsWorkspaceContent.kt")
            .assertContainsAll("R.string.settings_font_library_label")
    }

    @Test
    fun fontLibraryPageUsesComposeToolbarListAndImportFab() {
        val content = read("src/main/java/io/github/kwensiu/dpis/fonts/ui/FontLibraryContent.kt")
        val source = read("src/main/java/io/github/kwensiu/dpis/fonts/ui/FontLibrarySession.kt")

        content.assertContainsAll(
            "font_library_page_title",
            "SecondaryPageScaffold",
            "FloatingActionButton",
            "items(items, key = { it.id })",
            "font_library_empty",
        )
        read("src/main/java/io/github/kwensiu/dpis/fonts/ui/FontLibraryActivity.kt")
            .assertContainsAll("installFontLibrary")
        source.assertNotContainsAll("setContentView(R.layout.activity_font_library)")
    }

    private fun read(relativePath: String) = SourceSmokeTestPaths.read(relativePath)

    private fun String.assertContainsAll(vararg needles: String) {
        needles.forEach { assertTrue("Missing $it", contains(it)) }
    }

    private fun String.assertNotContainsAll(vararg needles: String) {
        needles.forEach { assertTrue("Unexpected $it", !contains(it)) }
    }
}
