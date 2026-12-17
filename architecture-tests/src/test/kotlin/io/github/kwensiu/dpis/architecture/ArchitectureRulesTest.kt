package io.github.kwensiu.dpis.architecture

import com.lemonappdev.konsist.api.Konsist
import com.lemonappdev.konsist.api.verify.assertTrue
import java.io.File
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ArchitectureRulesTest {
    private val knownUiRuntimeDependencies = mapOf(
        "main/java/io/github/kwensiu/dpis/ui/MainStartupSession.kt" to setOf(
            "io.github.kwensiu.dpis.runtime.ui.ModuleRuntimeReloadNoticeCoordinator",
        ),
        "main/java/io/github/kwensiu/dpis/settings/ui/SystemServerSettingsPageController.kt" to setOf(
            "io.github.kwensiu.dpis.runtime.delivery.RuntimeConfigDelivery",
            "io.github.kwensiu.dpis.runtime.delivery.RuntimeDebugPropertySyncer",
        ),
        "main/java/io/github/kwensiu/dpis/quickconfig/ui/QuickConfigComposeEditor.kt" to setOf(
            "io.github.kwensiu.dpis.runtime.delivery.PackageRuntimeProperties",
            "io.github.kwensiu.dpis.runtime.delivery.RuntimeConfigDelivery",
        ),
        "main/java/io/github/kwensiu/dpis/fonts/ui/FontDetailSession.kt" to setOf(
            "io.github.kwensiu.dpis.runtime.ConfigStoreFactory",
            "io.github.kwensiu.dpis.runtime.delivery.PackageRuntimeProperties",
            "io.github.kwensiu.dpis.runtime.delivery.RuntimeConfigDelivery",
        ),
        "main/java/io/github/kwensiu/dpis/fonts/ui/FontLibrarySession.kt" to setOf(
            "io.github.kwensiu.dpis.runtime.ConfigStoreFactory",
            "io.github.kwensiu.dpis.runtime.delivery.RuntimeConfigDelivery",
        ),
        "main/java/io/github/kwensiu/dpis/diagnostics/ui/LogGate.kt" to setOf(
            "io.github.kwensiu.dpis.runtime.delivery.RuntimeConfigDelivery",
            "io.github.kwensiu.dpis.runtime.delivery.RuntimeDebugPropertySyncer",
        ),
    )

    private val sourceRoots = linkedMapOf(
        "main" to "app/src/main/java",
        "debug" to "app/src/debug/java",
        "modern" to "app/src/modern/java",
        "legacy" to "app/src/legacy/java",
    )

    private val knownFeatureUiDependencies = mapOf(
        "main/java/io/github/kwensiu/dpis/appconfig/ui/AppConfigEditorContent.kt" to setOf(
            "io.github.kwensiu.dpis.applist.ui.rememberInstalledAppIcon",
        ),
        "main/java/io/github/kwensiu/dpis/appconfig/ui/ComposeAppEditorActivityGateway.kt" to setOf(
            "io.github.kwensiu.dpis.quirks.ui.WechatDpiHelp",
        ),
        "main/java/io/github/kwensiu/dpis/applist/ui/AppListContent.kt" to setOf(
            "io.github.kwensiu.dpis.appconfig.ui.AppConfigEditorContent",
            "io.github.kwensiu.dpis.appconfig.ui.AppTypefacePickerPage",
            "io.github.kwensiu.dpis.fonts.ui.AppHookChainEditorPage",
            "io.github.kwensiu.dpis.fonts.ui.ConfigEditorAnimatedContent",
        ),
        "main/java/io/github/kwensiu/dpis/diagnostics/ui/FeedbackDiagnosticPreparationContent.kt" to setOf(
            "io.github.kwensiu.dpis.applist.ui.rememberInstalledAppIcon",
        ),
        "main/java/io/github/kwensiu/dpis/home/ui/HomeWorkspaceSession.kt" to setOf(
            "io.github.kwensiu.dpis.settings.ui.isHomeActivationDetectionEnabled",
            "io.github.kwensiu.dpis.settings.ui.isHomeEditButtonVisible",
        ),
        "main/java/io/github/kwensiu/dpis/onboarding/ui/OnboardingConfigurationContent.kt" to setOf(
            "io.github.kwensiu.dpis.settings.ui.ThemeAppearanceSettingsSection",
            "io.github.kwensiu.dpis.settings.ui.ThemeSegmentedSurfaceRow",
            "io.github.kwensiu.dpis.settings.ui.ThemeSettingsSection",
        ),
        "main/java/io/github/kwensiu/dpis/onboarding/ui/OnboardingConfigurationPresenter.kt" to setOf(
            "io.github.kwensiu.dpis.backup.ui.ConfigBackupHost",
            "io.github.kwensiu.dpis.settings.ui.interfaceScaleStore",
        ),
        "main/java/io/github/kwensiu/dpis/onboarding/ui/OnboardingWelcomeContent.kt" to setOf(
            "io.github.kwensiu.dpis.settings.ui.SettingsChoiceMenu",
            "io.github.kwensiu.dpis.settings.ui.SettingsChoiceOption",
        ),
        "main/java/io/github/kwensiu/dpis/quickconfig/ui/QuickConfigComposeEditor.kt" to setOf(
            "io.github.kwensiu.dpis.appconfig.ui.AppConfigTypefaceLabels",
        ),
        "main/java/io/github/kwensiu/dpis/quickconfig/ui/QuickConfigContent.kt" to setOf(
            "io.github.kwensiu.dpis.appconfig.ui.AppConfigEditorContent",
            "io.github.kwensiu.dpis.fonts.ui.AppHookChainEditorPage",
        ),
        "main/java/io/github/kwensiu/dpis/quickconfig/ui/QuickConfigDiagnosticSession.kt" to setOf(
            "io.github.kwensiu.dpis.diagnostics.ui.LogGate",
            "io.github.kwensiu.dpis.diagnostics.ui.PackagingDialog",
            "io.github.kwensiu.dpis.diagnostics.ui.ResultSheet",
        ),
        "main/java/io/github/kwensiu/dpis/settings/ui/SystemServerSettingsPageController.kt" to setOf(
            "io.github.kwensiu.dpis.backup.ui.ConfigBackupHost",
            "io.github.kwensiu.dpis.diagnostics.ui.FontDebugComposeSheet",
            "io.github.kwensiu.dpis.diagnostics.ui.FontDebugComposeSheet.show",
        ),
        "main/java/io/github/kwensiu/dpis/templates/ui/QuickTemplateTargetsPresentationController.kt" to setOf(
            "io.github.kwensiu.dpis.applist.ui.InstalledAppCatalogCoordinator",
        ),
        "main/java/io/github/kwensiu/dpis/templates/ui/TemplateEditorContent.kt" to setOf(
            "io.github.kwensiu.dpis.fonts.ui.ConfigEditorAnimatedContent",
        ),
        "main/java/io/github/kwensiu/dpis/templates/ui/TemplateWorkspaceContent.kt" to setOf(
            "io.github.kwensiu.dpis.appconfig.ui.AppTypefacePickerPage",
            "io.github.kwensiu.dpis.fonts.ui.HookChainEditorPage",
        ),
        "main/java/io/github/kwensiu/dpis/updates/ui/MainUpdateSession.kt" to setOf(
            "io.github.kwensiu.dpis.applist.ui.InstalledAppsLoadSession",
            "io.github.kwensiu.dpis.onboarding.ui.OnboardingConfigurationPresenter",
            "io.github.kwensiu.dpis.onboarding.ui.OnboardingGate",
        ),
    )

    private val knownRuntimeUiDependencies = mapOf(
        "main/java/io/github/kwensiu/dpis/runtime/ui/ModuleRuntimeReloadNoticeCoordinator.kt" to setOf(
            "io.github.kwensiu.dpis.tools.ui.ModuleRuntimeReloadComposeDialog",
        ),
        "main/java/io/github/kwensiu/dpis/runtime/ui/RuntimeLaunchSession.kt" to setOf(
            "io.github.kwensiu.dpis.process.ui.ProcessActionConfirm",
            "io.github.kwensiu.dpis.process.ui.ProcessActionHandler",
        ),
    )

    private val productionScopes by lazy {
        val repositoryRoot = requireNotNull(System.getProperty("repoRoot"))
        sourceRoots.mapValues { (_, sourceRoot) ->
            Konsist.scopeFromExternalDirectory(
                File(repositoryRoot, sourceRoot).absolutePath,
            )
        }
    }

    @Test
    fun `each production source set contains Kotlin files`() {
        productionScopes.forEach { (sourceSet, scope) ->
            assertFalse(scope.files.isEmpty(), "$sourceSet source set must contain Kotlin files")
        }
    }

    @Test
    fun `main and flavor source sets do not import flavor-only runtime adapters`() {
        val forbiddenBySourceSet = mapOf(
            "main" to setOf(
                "io.github.kwensiu.dpis.entry",
                "io.github.kwensiu.dpis.runtime.modern",
                "io.github.kwensiu.dpis.runtime.legacy",
            ),
            "debug" to setOf(
                "io.github.kwensiu.dpis.entry",
                "io.github.kwensiu.dpis.runtime.modern",
                "io.github.kwensiu.dpis.runtime.legacy",
            ),
            "modern" to setOf(
                "io.github.kwensiu.dpis.runtime.legacy",
                "io.github.kwensiu.dpis.entry.LegacyHookEntry",
            ),
            "legacy" to setOf(
                "io.github.kwensiu.dpis.runtime.modern",
                "io.github.kwensiu.dpis.entry.ModernHookEntry",
            ),
        )

        forbiddenBySourceSet.forEach { (sourceSet, forbiddenPrefixes) ->
            val forbiddenImports = productionScopes.getValue(sourceSet).files
                .flatMap { file -> file.imports.map { it.name } }
                .filter { importedName ->
                    forbiddenPrefixes.any { prefix ->
                        importedName == prefix || importedName.startsWith("$prefix.")
                    }
                }
            assertFalse(
                forbiddenImports.isNotEmpty(),
                "$sourceSet must not depend on flavor-only declarations: $forbiddenImports",
            )
        }
    }

    @Test
    fun `production Kotlin packages match their directory paths`() {
        productionScopes.values.forEach { scope ->
            scope.packages.assertTrue { it.hasMatchingPath }
        }
    }

    @Test
    fun `production Kotlin packages stay under the app namespace`() {
        productionScopes.values.forEach { scope ->
            scope.files.assertTrue { it.hasPackage("io.github.kwensiu.dpis..") }
        }
    }

    @Test
    fun `feature UI dependencies stay within the recorded migration baseline`() {
        val actualDependencies = productionScopes.values
            .flatMap { it.files }
            .filter { file ->
                val packageName = file.packagee?.name.orEmpty()
                val packageParts = packageName.split('.')
                "ui" in packageParts &&
                    packageName.startsWith("io.github.kwensiu.dpis.") &&
                    packageParts.getOrNull(4) !in setOf("ui", "runtime")
            }
            .mapNotNull { file ->
                val sourceOwner = file.packagee?.name.orEmpty().split('.').getOrNull(4)
                val imports = file.imports
                    .map { it.name }
                    .filter { importName ->
                        val importParts = importName.split('.')
                        importName.startsWith("io.github.kwensiu.dpis.") &&
                            "ui" in importParts &&
                            importParts.getOrNull(4) !in setOf("ui", "runtime", sourceOwner)
                    }
                    .toSet()
                imports.takeIf { it.isNotEmpty() }?.let { file.path to it }
            }
            .associate { (path, imports) ->
                path.replace(File.separatorChar, '/').substringAfter("/app/src/") to imports
            }

        assertEquals(
            knownFeatureUiDependencies,
            actualDependencies,
            "Review feature UI dependencies; remove repaired edges and record intentional exceptions",
        )
    }

    @Test
    fun `shared UI does not depend on feature UI`() {
        val actualDependencies = productionScopes.values
            .flatMap { it.files }
            .filter { file ->
                val packageParts = file.packagee?.name.orEmpty().split('.')
                packageParts.take(5) == listOf("io", "github", "kwensiu", "dpis", "ui") &&
                    packageParts.getOrNull(5) in setOf("design", "dialog", "dialogs", "editor", "interop", "workspace")
            }
            .mapNotNull { file ->
                val imports = file.imports
                    .map { it.name }
                    .filter { importName ->
                        val importParts = importName.split('.')
                        importName.startsWith("io.github.kwensiu.dpis.") &&
                            "ui" in importParts &&
                            importParts.getOrNull(4) !in setOf("ui", "runtime")
                    }
                    .toSet()
                imports.takeIf { it.isNotEmpty() }?.let { file.path to it }
            }
            .associate { (path, imports) ->
                path.replace(File.separatorChar, '/').substringAfter("/app/src/") to imports
            }

        assertTrue(
            actualDependencies.isEmpty(),
            "Shared UI must not depend on feature UI: $actualDependencies",
        )
    }

    @Test
    fun `runtime-owned UI feature dependencies stay within the recorded migration baseline`() {
        val actualDependencies = productionScopes.values
            .flatMap { it.files }
            .filter { file ->
                val packageName = file.packagee?.name.orEmpty()
                packageName == "io.github.kwensiu.dpis.runtime.ui" ||
                    packageName.startsWith("io.github.kwensiu.dpis.runtime.ui.")
            }
            .mapNotNull { file ->
                val imports = file.imports
                    .map { it.name }
                    .filter { importName ->
                        val importParts = importName.split('.')
                        importName.startsWith("io.github.kwensiu.dpis.") &&
                            "ui" in importParts &&
                            importParts.getOrNull(4) !in setOf("ui", "runtime")
                    }
                    .toSet()
                imports.takeIf { it.isNotEmpty() }?.let { file.path to it }
            }
            .associate { (path, imports) ->
                path.replace(File.separatorChar, '/').substringAfter("/app/src/") to imports
            }

        assertEquals(
            knownRuntimeUiDependencies,
            actualDependencies,
            "Review runtime-owned UI dependencies on feature UI; keep the runtime/UI distinction explicit",
        )
    }

    @Test
    fun `UI runtime dependencies stay within the recorded migration baseline`() {
        val actualDependencies = productionScopes.values
            .flatMap { it.files }
            .filter { file ->
                val packageName = file.packagee?.name.orEmpty()
                "ui" in packageName.split('.') &&
                    !packageName.startsWith("io.github.kwensiu.dpis.runtime.")
            }
            .mapNotNull { file ->
                val imports = file.imports
                    .map { it.name }
                    .filter { it == "io.github.kwensiu.dpis.runtime" || it.startsWith("io.github.kwensiu.dpis.runtime.") }
                    .toSet()
                imports.takeIf { it.isNotEmpty() }?.let { file.path to it }
            }
            .associate { (path, imports) ->
                path.replace(File.separatorChar, '/').substringAfter("/app/src/") to imports
            }

        assertEquals(
            knownUiRuntimeDependencies,
            actualDependencies,
            "Remove repaired dependencies from the baseline; new UI/runtime dependencies need review",
        )
    }
}
