package io.github.kwensiu.dpis.shell

import android.content.Intent
import io.github.kwensiu.dpis.isDuplicateMainEntry
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MainActivityEntryTest {
    private val main = "io.github.kwensiu.dpis.MainActivity"
    private val launcher = setOf(Intent.CATEGORY_LAUNCHER)
    private val moduleSettings = setOf("de.robv.android.xposed.category.MODULE_SETTINGS")

    @Test
    fun switchingBetweenLauncherAndModuleSettingsKeepsTheExistingTask() {
        assertTrue(isDuplicateMainEntry(Intent.ACTION_MAIN, moduleSettings, false) { "${main}Launcher" })
        assertTrue(isDuplicateMainEntry(Intent.ACTION_MAIN, launcher, false) { main })
    }

    @Test
    fun firstLaunchFromEitherEntryStartsNormally() {
        for (categories in listOf(launcher, moduleSettings)) {
            assertFalse(isDuplicateMainEntry(Intent.ACTION_MAIN, categories, true) { main })
        }
    }

    @Test
    fun nonRootEntryStillStartsWhenTheTaskHasNoKnownMainActivity() {
        assertFalse(isDuplicateMainEntry(Intent.ACTION_MAIN, moduleSettings, false) { "other.Activity" })
        assertFalse(isDuplicateMainEntry(Intent.ACTION_MAIN, launcher, false) { null })
    }

    @Test
    fun notificationAndOtherIntentsAreNotDuplicateEntries() {
        assertFalse(isDuplicateMainEntry(null, null, false) { main })
        assertFalse(isDuplicateMainEntry(Intent.ACTION_VIEW, launcher, false) { main })
        assertFalse(isDuplicateMainEntry(Intent.ACTION_MAIN, null, false) { main })
        assertFalse(isDuplicateMainEntry(Intent.ACTION_MAIN, setOf(Intent.CATEGORY_DEFAULT), false) { main })
    }
}
