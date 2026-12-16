package io.github.kwensiu.dpis.templates

import io.github.kwensiu.dpis.FakePrefs
import io.github.kwensiu.dpis.config.DpisConfigStore
import io.github.kwensiu.dpis.config.PackageConfigValue
import io.github.kwensiu.dpis.fonts.runtime.FontApplyMode
import io.github.kwensiu.dpis.fonts.runtime.PropertyKeys
import io.github.kwensiu.dpis.runtime.delivery.PackageRuntimeProperties
import io.github.kwensiu.dpis.viewport.ViewportApplyMode
import io.github.kwensiu.dpis.viewport.ViewportTargetSpec
import io.github.kwensiu.dpis.viewport.ViewportTargetType
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit.SECONDS
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QuickTemplateApplyCoordinatorTest {
    @Test
    fun publishesEachPackageAfterItsTemplateValueIsSaved() {
        val writer = FakeWriter()
        val publishedValues = linkedMapOf<String?, TemplateConfigValue?>()
        val value = templateValue()
        val coordinator = QuickTemplateApplyCoordinator<TemplateConfigValue>(writer, { packageName ->
            publishedValues[packageName] = writer.savedValues[packageName]
        })

        val result = coordinator.apply(
            template(
                orderedSet("com.example.one", "com.example.two"),
                value,
            )
        )

        assertFalse(result.emptySelection)
        assertEquals(2, result.successCount())
        assertEquals(0, result.failureCount())
        assertEquals(listOf("com.example.one", "com.example.two"), writer.writes)
        assertEquals(mapOf("com.example.one" to value, "com.example.two" to value), publishedValues)
    }

    @Test
    fun unreadyTemplateApplyDoesNotWriteOrPublishSelectedPackages() {
        val writer = FakeWriter()
        val publisher = RecordingPublisher()
        val coordinator =
            QuickTemplateApplyCoordinator<TemplateConfigValue>(writer, publisher) { false }

        val result = coordinator.apply(
            template(
                orderedSet("com.example.one", "com.example.two"),
                templateValue(),
            )
        )

        assertEquals(0, result.successCount())
        assertEquals(2, result.failureCount())
        assertTrue(writer.writes.isEmpty())
        assertTrue(publisher.publishedPackages.isEmpty())
    }

    @Test
    fun overwritesConfiguredPackagesAndCountsThemInPlan() {
        val writer = FakeWriter().apply { configuredPackages.add("com.example.configured") }
        val coordinator =
            QuickTemplateApplyCoordinator<TemplateConfigValue>(writer, RecordingPublisher())

        val plan = coordinator.plan(
            template(
                orderedSet("com.example.configured", "com.example.new"),
                templateValue(),
            )
        )

        assertEquals(2, plan.targetCount)
        assertEquals(1, plan.overwriteCount)
    }

    @Test
    fun partialWriteFailureIsSummarizedWithoutRollback() {
        val writer = FakeWriter().apply { failedPackages.add("com.example.fail") }
        val publisher = BatchRecordingPublisher()
        val coordinator = QuickTemplateApplyCoordinator<TemplateConfigValue>(writer, publisher)

        val result = coordinator.apply(
            template(
                orderedSet("com.example.ok", "com.example.fail"),
                templateValue(),
            )
        )

        assertEquals(listOf("com.example.ok"), result.successfulPackages)
        assertEquals(listOf("com.example.fail"), result.failedPackages)
        assertEquals(listOf("com.example.ok", "com.example.fail"), writer.writes)
        assertEquals(1, publisher.batchCalls)
        assertEquals(listOf("com.example.ok"), publisher.batchedPackages)
        assertTrue(publisher.publishedPackages.isEmpty())
    }

    @Test
    fun emptySelectionBlocksApplyBeforeWriting() {
        val writer = FakeWriter()
        val coordinator =
            QuickTemplateApplyCoordinator<TemplateConfigValue>(writer, RecordingPublisher())

        val result = coordinator.apply(template(emptySet(), templateValue()))

        assertTrue(result.emptySelection)
        assertTrue(writer.writes.isEmpty())
    }

    @Test
    fun applyNormalizesPackageNamesBeforeWritingAndPublishing() {
        val writer = FakeWriter()
        val publisher = RecordingPublisher()
        val coordinator = QuickTemplateApplyCoordinator<TemplateConfigValue>(writer, publisher)

        val result = coordinator.apply(
            template(
                orderedSet("  com.example.target  ", "", "   "),
                templateValue(),
            )
        )

        assertEquals(listOf("com.example.target"), writer.writes)
        assertEquals(writer.writes, publisher.publishedPackages)
        assertEquals(writer.writes, result.successfulPackages)
    }

    @Test
    fun missingWriterReportsFailureWithoutPublishing() {
        val publisher = RecordingPublisher()
        val coordinator = QuickTemplateApplyCoordinator<TemplateConfigValue>(null, publisher)

        val result = coordinator.apply(
            template(
                orderedSet("com.example.target"),
                templateValue(),
            )
        )

        assertFalse(result.emptySelection)
        assertEquals(0, result.successCount())
        assertEquals(0, result.failureCount())
        assertTrue(publisher.publishedPackages.isEmpty())
    }

    @Test
    fun targetFilterSkipsStalePackagesBeforePlanningAndWriting() {
        val writer = FakeWriter().apply {
            configuredPackages.addAll(listOf("com.example.installed", "com.example.removed"))
        }
        val publisher = RecordingPublisher()
        val coordinator = QuickTemplateApplyCoordinator<TemplateConfigValue>(writer, publisher)
        val installedOnly = QuickTemplateApplyCoordinator.TargetPackageFilter {
            it != "com.example.removed"
        }
        val template = template(
            orderedSet("com.example.installed", "com.example.removed"),
            templateValue(),
        )

        val plan = coordinator.plan(template, installedOnly)
        val result = coordinator.apply(template, installedOnly)

        assertEquals(1, plan.targetCount)
        assertEquals(1, plan.overwriteCount)
        assertEquals(listOf("com.example.installed"), writer.writes)
        assertEquals(listOf("com.example.installed"), publisher.publishedPackages)
        assertEquals(listOf("com.example.installed"), result.successfulPackages)
        assertTrue(result.failedPackages.isEmpty())
    }

    @Test
    fun storeBackedApplyPersistsTemplateFieldsWithoutCopyingNonTemplateFields() {
        val prefs = FakePrefs()
        val store = DpisConfigStore(prefs)
        assertTrue(
            store.writePackageConfig(
                "com.tencent.mm",
                PackageConfigValue(
                    ViewportTargetSpec.relativeScale(120000),
                    ViewportTargetType.RELATIVE_SCALE,
                    ViewportApplyMode.SYSTEM,
                    130,
                    FontApplyMode.FIELD_REWRITE,
                    "source_font",
                    "resources_font",
                    false,
                    600,
                ),
            )
        )
        val coordinator = QuickTemplateApplyAdapters.from(store) { true }
        val sourceValue = store.readPackageTemplateConfigValue("com.tencent.mm")

        val result = coordinator.apply(template(orderedSet("com.example.target"), sourceValue))

        assertEquals(1, result.successCount())
        assertEquals(sourceValue, store.readPackageTemplateConfigValue("com.example.target"))
        assertEquals(130, store.getTargetFontScalePercent("com.example.target"))
        assertEquals("source_font", store.getTargetTypefaceId("com.example.target"))
        assertTrue(store.isTargetDpisEnabled("com.example.target"))
        assertNull(store.getWechatDpi("com.example.target"))
        assertFalse(prefs.contains("target.com.example.target.dpis_enabled"))
        assertFalse(prefs.contains("package_config.com.example.target.target.dpis_enabled"))
        assertFalse(prefs.contains("wechat.com.example.target.dpi"))
        assertFalse(prefs.contains("package_config.com.example.target.app.wechat_dpi"))
    }

    @Test
    fun legacyFontScaleWithoutModePublishesEffectiveConfigOnFirstSync() {
        val packageName = "com.example.target"
        val owner = 10
        val templatePrefs = FakePrefs()
        assertTrue(
            templatePrefs.edit()
                .putString("template.template_a.name", "Large text")
                .putStringSet("template.template_a.selected_packages", setOf(packageName))
                .putInt("template.template_a.config.font.scale_percent", 115)
                .commit(),
        )
        val template = checkNotNull(QuickTemplateStore(templatePrefs).read("template_a"))
        val store = DpisConfigStore(FakePrefs(), owner)
        val commands = LinkedBlockingQueue<String>()
        val runtimeProperties = PackageRuntimeProperties { command -> commands.offer(command) }
        val coordinator = QuickTemplateApplyAdapters.from(store, { true }, null, runtimeProperties)

        val result = coordinator.apply(template)

        assertEquals(listOf(packageName), result.successfulPackages)
        assertEquals(115, store.getTargetFontScalePercent(packageName))
        assertEquals(FontApplyMode.SYSTEM_EMULATION, store.getTargetFontApplyMode(packageName))

        val firstCommand = checkNotNull(commands.poll(5, SECONDS)) { "No initial property sync" }
        val writes = Regex("setprop '([^']+)' '([^']*)'").findAll(firstCommand)
            .groupBy({ it.groupValues[1] }, { it.groupValues[2] })
        for (persistent in listOf(false, true)) {
            val scaleKey = PropertyKeys.name(packageName, owner, "compatfont", persistent)
            val modeKey = PropertyKeys.name(packageName, owner, "fontmode", persistent)
            assertEquals(listOf("115"), writes[scaleKey])
            assertEquals(listOf(FontApplyMode.SYSTEM_EMULATION), writes[modeKey])
        }
    }

    private fun template(
        packages: Set<String>,
        value: TemplateConfigValue,
    ) = QuickTemplateStore.QuickTemplate(
        "template_a",
        "Compact",
        1L,
        LinkedHashSet(packages),
        value,
    )

    private fun templateValue() = TemplateConfigValueAdapters.fromViewportTargetSpec(
        ViewportTargetSpec.absoluteDp(411),
        ViewportApplyMode.AUTO,
        115,
        FontApplyMode.SYSTEM_EMULATION,
        "font_a",
        "resources_font",
    )

    private fun orderedSet(vararg values: String) = LinkedHashSet(values.toList())

    private class FakeWriter : QuickTemplateApplyCoordinator.ConfigWriter<TemplateConfigValue?> {
        val configuredPackages = LinkedHashSet<String>()
        val failedPackages = LinkedHashSet<String>()
        val writes = ArrayList<String>()
        val savedValues = mutableMapOf<String, TemplateConfigValue?>()

        override fun hasRealPackageConfig(packageName: String?): Boolean =
            packageName in configuredPackages

        override fun writePackageTemplateConfigValue(
            packageName: String?,
            value: TemplateConfigValue?,
        ): Boolean {
            writes.add(packageName!!)
            if (packageName in failedPackages) return false
            savedValues[packageName] = value
            return true
        }
    }

    private class RecordingPublisher : QuickTemplateApplyCoordinator.RuntimePublisher {
        val publishedPackages = ArrayList<String>()

        override fun publish(packageName: String?) {
            publishedPackages.add(packageName!!)
        }
    }

    private class BatchRecordingPublisher : QuickTemplateApplyCoordinator.RuntimePublisher {
        val publishedPackages = ArrayList<String>()
        val batchedPackages = ArrayList<String?>()
        var batchCalls = 0

        override fun publish(packageName: String?) {
            publishedPackages.add(packageName!!)
        }

        override fun publishSuccessfulPackages(packages: Collection<String?>) {
            batchCalls++
            batchedPackages.addAll(packages)
        }
    }
}
