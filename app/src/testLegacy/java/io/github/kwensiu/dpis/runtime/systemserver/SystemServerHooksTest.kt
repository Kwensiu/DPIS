package io.github.kwensiu.dpis.runtime.systemserver

import android.content.pm.ActivityInfo
import android.content.res.Configuration
import io.github.kwensiu.dpis.config.ConfigSnapshot
import io.github.kwensiu.dpis.config.PackageConfigSnapshot
import io.github.kwensiu.dpis.config.PerAppDisplayConfigSource
import io.github.kwensiu.dpis.fonts.runtime.FontApplyMode
import io.github.kwensiu.dpis.hooks.HookDomainOverride
import io.github.kwensiu.dpis.viewport.ViewportApplyMode
import io.github.kwensiu.dpis.viewport.ViewportTargetSpec
import org.junit.Assert.assertEquals
import org.junit.Test

class SystemServerHooksTest {
    @Test
    fun systemModeLaunchActivityItemAppliesViewportConfiguration() {
        val packageName = "com.android.chrome"
        val configuration = configuration(462, 1001, 462, 374, 1.15f)

        SystemServerHooks.applyLaunchActivityItemArgs(
            sourceFor(packageName, ViewportApplyMode.SYSTEM),
            arrayOf(activityInfo(packageName), configuration),
        )

        assertEquals(924, configuration.screenWidthDp)
        assertEquals(2002, configuration.screenHeightDp)
        assertEquals(924, configuration.smallestScreenWidthDp)
        assertEquals(187, configuration.densityDpi)
    }

    @Test
    fun compatModeLaunchActivityItemDoesNotApplyViewportConfiguration() {
        val packageName = "com.android.chrome"
        val configuration = configuration(462, 1001, 462, 374, 1.15f)

        SystemServerHooks.applyLaunchActivityItemArgs(
            sourceFor(packageName, ViewportApplyMode.COMPAT),
            arrayOf(activityInfo(packageName), configuration),
        )

        assertEquals(462, configuration.screenWidthDp)
        assertEquals(1001, configuration.screenHeightDp)
        assertEquals(462, configuration.smallestScreenWidthDp)
        assertEquals(374, configuration.densityDpi)
    }

    @Test
    fun systemModeLaunchActivityItemObjectAppliesViewportConfiguration() {
        val packageName = "com.android.chrome"
        val item = LaunchActivityItemStub(
            activityInfo(packageName),
            configuration(462, 1001, 462, 374, 1.15f),
            configuration(462, 1001, 462, 374, 1.15f),
        )

        SystemServerHooks.applyLaunchActivityItemObject(
            sourceFor(packageName, ViewportApplyMode.SYSTEM),
            item,
        )

        assertEquals(924, item.mCurConfig.screenWidthDp)
        assertEquals(2002, item.mCurConfig.screenHeightDp)
        assertEquals(924, item.mCurConfig.smallestScreenWidthDp)
        assertEquals(187, item.mCurConfig.densityDpi)
        assertEquals(924, item.mOverrideConfig.screenWidthDp)
        assertEquals(2002, item.mOverrideConfig.screenHeightDp)
        assertEquals(924, item.mOverrideConfig.smallestScreenWidthDp)
        assertEquals(187, item.mOverrideConfig.densityDpi)
    }

    @Test
    fun compatModeLaunchActivityItemObjectDoesNotApplyViewportConfiguration() {
        val packageName = "com.android.chrome"
        val item = LaunchActivityItemStub(
            activityInfo(packageName),
            configuration(462, 1001, 462, 374, 1.15f),
            configuration(462, 1001, 462, 374, 1.15f),
        )

        SystemServerHooks.applyLaunchActivityItemObject(
            sourceFor(packageName, ViewportApplyMode.COMPAT),
            item,
        )

        assertEquals(462, item.mCurConfig.screenWidthDp)
        assertEquals(1001, item.mCurConfig.screenHeightDp)
        assertEquals(462, item.mCurConfig.smallestScreenWidthDp)
        assertEquals(374, item.mCurConfig.densityDpi)
        assertEquals(462, item.mOverrideConfig.screenWidthDp)
        assertEquals(1001, item.mOverrideConfig.screenHeightDp)
        assertEquals(462, item.mOverrideConfig.smallestScreenWidthDp)
        assertEquals(374, item.mOverrideConfig.densityDpi)
    }

    @Test
    fun missingActivityUidFailsClosedInsteadOfUsingUserZero() {
        val packageName = "com.android.chrome"
        val configuration = configuration(462, 1001, 462, 374, 1.15f)

        SystemServerHooks.applyLaunchActivityItemArgs(
            sourceFor(packageName, ViewportApplyMode.SYSTEM),
            arrayOf(activityInfoWithoutUid(packageName), configuration),
        )

        assertEquals(462, configuration.screenWidthDp)
        assertEquals(374, configuration.densityDpi)
    }

    @Test
    fun user999ActivityUidSelectsUser999SnapshotForFontOnlyConfig() {
        val packageName = "com.android.chrome"
        val configuration = configuration(462, 1001, 462, 374, 1.15f)

        SystemServerHooks.applyLaunchActivityItemArgs(
            sourceFor(packageName, ViewportApplyMode.SYSTEM, 999),
            arrayOf(activityInfo(packageName, 99910088), configuration),
        )

        assertEquals(462, configuration.screenWidthDp)
        assertEquals(374, configuration.densityDpi)
        assertEquals(1.3f, configuration.fontScale, 0.0001f)
    }

    @Test
    fun user999LaunchActivityItemObjectUsesUser999SnapshotForFontOnlyConfig() {
        val packageName = "com.android.chrome"
        val item = LaunchActivityItemStub(
            activityInfo(packageName, 99910088),
            configuration(462, 1001, 462, 374, 1.15f),
            configuration(462, 1001, 462, 374, 1.15f),
        )

        SystemServerHooks.applyLaunchActivityItemObject(
            sourceFor(packageName, ViewportApplyMode.SYSTEM, 999),
            item,
        )

        assertEquals(462, item.mCurConfig.screenWidthDp)
        assertEquals(374, item.mCurConfig.densityDpi)
        assertEquals(1.3f, item.mCurConfig.fontScale, 0.0001f)
        assertEquals(1.3f, item.mOverrideConfig.fontScale, 0.0001f)
    }

    private fun sourceFor(
        packageName: String,
        mode: String,
    ): PerAppDisplayConfigSource = sourceFor(packageName, mode, 0)

    private fun sourceFor(
        packageName: String,
        mode: String,
        ownerUserId: Int,
    ): PerAppDisplayConfigSource {
        val configuredPackages = linkedSetOf(packageName)
        val packages = linkedMapOf<String, PackageConfigSnapshot>()
        val userZero = ownerUserId == 0
        packages[packageName] = PackageConfigSnapshot(
            packageName,
            true,
            if (userZero) ViewportTargetSpec.relativeScale(200000) else ViewportTargetSpec.off(),
            if (userZero) mode else ViewportApplyMode.OFF,
            if (userZero) null else 130,
            if (userZero) FontApplyMode.OFF else FontApplyMode.SYSTEM_EMULATION,
            null,
            false,
            false,
            false,
            HookDomainOverride.automatic(),
        )
        val snapshot = ConfigSnapshot(
            configuredPackages,
            packages,
            true,
            true,
            true,
            true,
            true,
            true,
            ownerUserId,
        )
        return PerAppDisplayConfigSource(snapshot)
    }

    private fun activityInfo(packageName: String): ActivityInfo = activityInfo(packageName, 10088)

    private fun activityInfo(packageName: String, uid: Int): ActivityInfo = ActivityInfo().apply {
        this.packageName = packageName
        applicationInfo = android.content.pm.ApplicationInfo().apply {
            this.packageName = packageName
            this.uid = uid
        }
    }

    private fun activityInfoWithoutUid(packageName: String): ActivityInfo = ActivityInfo().apply {
        this.packageName = packageName
    }

    private fun configuration(
        widthDp: Int,
        heightDp: Int,
        smallestWidthDp: Int,
        densityDpi: Int,
        fontScale: Float,
    ): Configuration = Configuration().apply {
        screenWidthDp = widthDp
        screenHeightDp = heightDp
        smallestScreenWidthDp = smallestWidthDp
        this.densityDpi = densityDpi
        this.fontScale = fontScale
    }

    private data class LaunchActivityItemStub(
        val mInfo: ActivityInfo,
        val mCurConfig: Configuration,
        val mOverrideConfig: Configuration,
    )
}
