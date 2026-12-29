package io.github.kwensiu.dpis.baselineprofile

import androidx.benchmark.macro.BaselineProfileMode
import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.ExperimentalMetricApi
import androidx.benchmark.macro.StartupMode
import androidx.benchmark.macro.TraceSectionMetric
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import androidx.test.uiautomator.By
import io.github.kwensiu.dpis.baselineprofile.DpisProfileJourneys.TAG_NAV_APP
import io.github.kwensiu.dpis.baselineprofile.DpisProfileJourneys.openWorkspace
import io.github.kwensiu.dpis.baselineprofile.DpisProfileJourneys.startManagerAndDismissOverlays
import io.github.kwensiu.dpis.baselineprofile.DpisProfileJourneys.targetPackageName
import io.github.kwensiu.dpis.baselineprofile.DpisProfileJourneys.waitForDisplayedAppListRow
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Measures only entering the app list and rendering its initial visible rows.
 * Scrolling is deliberately covered by [DpisAppsScrollBenchmarks] instead.
 */
@OptIn(ExperimentalMetricApi::class)
@RunWith(AndroidJUnit4::class)
@LargeTest
class DpisAppsFirstRowsBenchmarks {
    @get:Rule
    val rule = MacrobenchmarkRule()

    @Test
    fun appsFirstRowsWithBaselineProfiles() {
        rule.measureRepeated(
            packageName = targetPackageName(),
            metrics = listOf(
                TraceSectionMetric("DPIS.AppList.firstRowsDraw", TraceSectionMetric.Mode.Sum),
                TraceSectionMetric("DPIS.AppList.firstIconDraw", TraceSectionMetric.Mode.Sum),
                TraceSectionMetric("DPIS.AppList.firstRowsLayout", TraceSectionMetric.Mode.Sum),
                TraceSectionMetric("DPIS.AppList.packageManager", TraceSectionMetric.Mode.Sum),
                TraceSectionMetric("DPIS.AppList.rootPackages", TraceSectionMetric.Mode.Sum),
                TraceSectionMetric("DPIS.AppList.configRows", TraceSectionMetric.Mode.Sum),
                TraceSectionMetric("DPIS.AppList.deliver", TraceSectionMetric.Mode.Sum),
                TraceSectionMetric("DPIS.AppList.presentation", TraceSectionMetric.Mode.Sum),
                TraceSectionMetric("DPIS.AppList.scope", TraceSectionMetric.Mode.Sum),
                TraceSectionMetric("DPIS.AppList.catalog", TraceSectionMetric.Mode.Sum),
                TraceSectionMetric("DPIS.AppList.sections", TraceSectionMetric.Mode.Sum),
            ),
            compilationMode = CompilationMode.Partial(BaselineProfileMode.Require),
            startupMode = StartupMode.COLD,
            iterations = 10,
            setupBlock = { pressHome() },
            measureBlock = {
                startManagerAndDismissOverlays()
                if (device.findObject(By.res(TAG_NAV_APP))?.isSelected != true) {
                    openWorkspace(TAG_NAV_APP, settleMs = 0L)
                }
                waitForDisplayedAppListRow()
            },
        )
    }
}
