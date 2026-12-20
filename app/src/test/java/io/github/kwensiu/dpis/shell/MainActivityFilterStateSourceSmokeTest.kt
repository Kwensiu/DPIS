package io.github.kwensiu.dpis.shell

import io.github.kwensiu.dpis.SourceSmokeTestPaths

import org.junit.Assert.assertTrue
import org.junit.Test

class MainActivityFilterStateSourceSmokeTest {
    @Test
    fun mainActivityLoadsAndSavesPersistedFilterState() {
        val startup = read(
            "src/main/java/io/github/kwensiu/dpis/ui/MainStartupSession.kt"
        )

        assertTrue(startup.contains("AppListFilterStateStore(activity)"))
        assertTrue(startup.contains("filterStore.load()"))
        assertTrue(startup.contains("filterState = retained.filterState"))
        assertTrue(startup.contains("filterState = AppListFilterState("))
        val hostWiring = read(
            "src/main/java/io/github/kwensiu/dpis/ui/MainHostWiringSession.kt"
        )
        assertTrue(hostWiring.contains("startupSession.filterStore?.save(filterState)"))
        assertTrue(hostWiring.contains("MainUiAction.filterChanged(filterState)"))
    }

    private fun read(relativePath: String): String = SourceSmokeTestPaths.read(relativePath)
}
