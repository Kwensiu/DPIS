package io.github.kwensiu.dpis.architecture

import com.lemonappdev.konsist.api.Konsist
import com.lemonappdev.konsist.api.verify.assertTrue
import java.io.File
import java.nio.file.Files
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

 data class FlavorDeclaration(val sourceSet: String, val packageName: String, val declarationNames: Set<String>)

private val rootUiOwners = setOf("appicon", "design", "dialog", "editor", "interop", "wear", "workspace")

internal fun isOwnedRootUiPackage(packageName: String): Boolean {
    val root = "io.github.kwensiu.dpis.ui"
    if (packageName == root) return true
    if (!packageName.startsWith("$root.")) return false
    return packageName.removePrefix("$root.").substringBefore('.') in rootUiOwners
}

internal fun isMisplacedFlavorDeclaration(declaration: FlavorDeclaration): Boolean {
    val packageName = declaration.packageName
    val entryPackage = packageName == "io.github.kwensiu.dpis.entry" || packageName.startsWith("io.github.kwensiu.dpis.entry.")
    val modernPackage = packageName == "io.github.kwensiu.dpis.runtime.modern" || packageName.startsWith("io.github.kwensiu.dpis.runtime.modern.")
    val legacyPackage = packageName == "io.github.kwensiu.dpis.runtime.legacy" || packageName.startsWith("io.github.kwensiu.dpis.runtime.legacy.")
    return when (declaration.sourceSet) {
        "main", "debug" -> entryPackage || modernPackage || legacyPackage
        "modern" -> legacyPackage || entryPackage && "LegacyHookEntry" in declaration.declarationNames
        "legacy" -> modernPackage || entryPackage && "ModernHookEntry" in declaration.declarationNames
        else -> false
    }
}

internal fun isFeatureUiPackage(packageName: String): Boolean {
    val parts = packageName.split('.')
    return parts.size >= 6 && parts.take(4) == listOf("io", "github", "kwensiu", "dpis") &&
        parts[4] !in setOf("ui", "runtime") && parts[5] == "ui"
}

internal fun isAppUiPackage(packageName: String): Boolean =
    packageName == "io.github.kwensiu.dpis.ui" ||
        packageName.startsWith("io.github.kwensiu.dpis.ui.") || isFeatureUiPackage(packageName)

class ArchitectureRulesTest {
    private val knownUiRuntimeDependencies = mapOf(
        "main/java/io/github/kwensiu/dpis/fonts/ui/FontLibraryRuntimeCoordinator.kt" to setOf(
            "io.github.kwensiu.dpis.runtime.ConfigStoreFactory",
            "io.github.kwensiu.dpis.runtime.delivery.PackageRuntimeProperties",
            "io.github.kwensiu.dpis.runtime.delivery.RuntimeConfigDelivery",
        ),
        "main/java/io/github/kwensiu/dpis/quickconfig/ui/QuickConfigProcessActionHost.kt" to setOf(
            "io.github.kwensiu.dpis.runtime.hyperos.HyperOsNativeProxyFacade",
        ),
        "main/java/io/github/kwensiu/dpis/process/ui/RestartActionNotifications.kt" to setOf(
            "io.github.kwensiu.dpis.runtime.ConfigStoreFactory",
        ),
        "main/java/io/github/kwensiu/dpis/quickconfig/ui/QuickConfigRuntimeHost.kt" to setOf(
            "io.github.kwensiu.dpis.runtime.delivery.PackageRuntimeProperties",
            "io.github.kwensiu.dpis.runtime.delivery.RuntimeConfigDelivery",
        ),
        "main/java/io/github/kwensiu/dpis/ui/MainStartupSession.kt" to setOf(
            "io.github.kwensiu.dpis.runtime.ui.ModuleRuntimeReloadNoticeCoordinator",
        ),
    )

    private val knownRuntimeUiFeatureDependencies = mapOf(
        "main/java/io/github/kwensiu/dpis/runtime/ui/RuntimeLaunchSession.kt" to setOf(
            "io.github.kwensiu.dpis.process.ui.ProcessActionConfirm",
            "io.github.kwensiu.dpis.process.ui.ProcessActionHandler",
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
            "io.github.kwensiu.dpis.applist.ui.StatusFormatter",
            "io.github.kwensiu.dpis.applist.ui.rememberInstalledAppIcon",
        ),
        "main/java/io/github/kwensiu/dpis/applist/ui/AppListContent.kt" to setOf(
            "io.github.kwensiu.dpis.appconfig.ui.AppConfigEditorContent",
            "io.github.kwensiu.dpis.fonts.ui.AppTypefacePickerPage",
            "io.github.kwensiu.dpis.fonts.ui.AppHookChainEditorPage",
        ),
        "main/java/io/github/kwensiu/dpis/home/ui/HomeWorkspaceSession.kt" to setOf(
            "io.github.kwensiu.dpis.process.ui.RestartActionDialogs",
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
        ),
        "main/java/io/github/kwensiu/dpis/quickconfig/ui/QuickConfigContent.kt" to setOf(
            "io.github.kwensiu.dpis.appconfig.ui.AppConfigEditorContent",
            "io.github.kwensiu.dpis.fonts.ui.AppHookChainEditorPage",
        ),
        "main/java/io/github/kwensiu/dpis/quickconfig/ui/QuickConfigDiagnosticHost.kt" to setOf(
            "io.github.kwensiu.dpis.diagnostics.ui.LogGate",
        ),
        "main/java/io/github/kwensiu/dpis/quickconfig/ui/QuickConfigDiagnosticSession.kt" to setOf(
            "io.github.kwensiu.dpis.diagnostics.ui.LogGate",
            "io.github.kwensiu.dpis.diagnostics.ui.PackagingDialog",
            "io.github.kwensiu.dpis.diagnostics.ui.ResultSheet",
        ),
        "main/java/io/github/kwensiu/dpis/quickconfig/ui/QuickConfigProcessActionHost.kt" to setOf(
            "io.github.kwensiu.dpis.process.ui.ProcessActionHandler",
        ),
        "main/java/io/github/kwensiu/dpis/settings/ui/SystemServerSettingsPageController.kt" to setOf(
            "io.github.kwensiu.dpis.backup.ui.ConfigBackupHost",
            "io.github.kwensiu.dpis.fonts.ui.FontDebugComposeSheet",
            "io.github.kwensiu.dpis.fonts.ui.FontDebugComposeSheet.show",
        ),
        "main/java/io/github/kwensiu/dpis/templates/ui/TemplateWorkspaceContent.kt" to setOf(
            "io.github.kwensiu.dpis.fonts.ui.AppTypefacePickerPage",
            "io.github.kwensiu.dpis.fonts.ui.HookChainEditorPage",
        ),
        "main/java/io/github/kwensiu/dpis/updates/ui/MainUpdateSession.kt" to setOf(
            "io.github.kwensiu.dpis.onboarding.ui.OnboardingConfigurationPresenter",
            "io.github.kwensiu.dpis.onboarding.ui.OnboardingGate",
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
    fun `guard predicates cover boundaries and all source sets`(){
        assertTrue(isOwnedRootUiPackage("io.github.kwensiu.dpis.ui"))
        assertTrue(isOwnedRootUiPackage("io.github.kwensiu.dpis.ui.dialog.components"))
        assertFalse(isOwnedRootUiPackage("io.github.kwensiu.dpis.ui.dialogs"))
        assertFalse(isOwnedRootUiPackage("io.github.kwensiu.dpis.ui.settings"))
        assertFalse(isOwnedRootUiPackage("io.github.kwensiu.dpis.ui.designish"))

        val declarations = listOf(
            FlavorDeclaration("main", "io.github.kwensiu.dpis.entry", setOf("ModernHookEntry")),
            FlavorDeclaration("debug", "io.github.kwensiu.dpis.runtime.legacy", setOf("LegacyAdapter")),
            FlavorDeclaration("modern", "io.github.kwensiu.dpis.runtime.legacy", setOf("LegacyAdapter")),
            FlavorDeclaration("modern", "io.github.kwensiu.dpis.entry", setOf("LegacyHookEntry")),
            FlavorDeclaration("legacy", "io.github.kwensiu.dpis.entry", setOf("ModernHookEntry")),
        )
        assertTrue(declarations.all(::isMisplacedFlavorDeclaration))
        assertFalse(isMisplacedFlavorDeclaration(FlavorDeclaration("modern", "io.github.kwensiu.dpis.runtime.modernish", setOf("LegacyHookEntry"))))
        assertFalse(isMisplacedFlavorDeclaration(FlavorDeclaration("legacy", "io.github.kwensiu.dpis.entry", setOf("NotModernHookEntry"))))
        assertTrue(isAppUiPackage("io.github.kwensiu.dpis.ui.editor"))
        assertTrue(isFeatureUiPackage("io.github.kwensiu.dpis.settings.ui.ThemeSection.*"))
        assertTrue(isAppUiPackage("io.github.kwensiu.dpis.settings.ui.ThemeSection.*"))
        assertFalse(isFeatureUiPackage("io.github.kwensiu.dpis.runtime.ui"))
        assertFalse(isAppUiPackage("io.github.kwensiu.dpis.runtime.ui"))
        assertFalse(isAppUiPackage("io.github.kwensiu.dpis.settings.uikit.ThemeSection"))
    }

    @Test
    fun `synthetic source scopes exercise flavor declarations`() {
        val root = Files.createTempDirectory("architecture-flavor-fixtures").toFile()
        try {
            val fixtures = listOf(
                Triple("main", "entry/ModernHookEntry.kt", "io.github.kwensiu.dpis.entry"),
                Triple("debug", "runtime/modern/ModernAdapter.kt", "io.github.kwensiu.dpis.runtime.modern"),
                Triple("modern", "entry/LegacyHookEntry.kt", "io.github.kwensiu.dpis.entry"),
                Triple("legacy", "runtime/modern/ModernAdapter.kt", "io.github.kwensiu.dpis.runtime.modern"),
            )
            fixtures.forEach { (sourceSet, path, packageName) ->
                val file = root.resolve("$sourceSet/java/$path")
                file.parentFile.mkdirs()
                val declarationName = when (sourceSet) {
                    "main" -> "ModernHookEntry"
                    "debug" -> "LegacyAdapter"
                    "modern" -> "LegacyHookEntry"
                    else -> "ModernAdapter"
                }
                file.writeText("package $packageName\nclass $declarationName")
                val scope = Konsist.scopeFromExternalDirectory(root.resolve("$sourceSet/java").absolutePath)
                val declaration = scope.files.single().let {
                    FlavorDeclaration(
                        sourceSet,
                        it.packagee?.name.orEmpty(),
                        (it.classes().map { declaration -> declaration.name } + it.objects().map { declaration -> declaration.name }).toSet(),
                    )
                }
                assertTrue(isMisplacedFlavorDeclaration(declaration), sourceSet)
            }
        } finally {
            root.deleteRecursively()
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
    fun `root UI packages stay within shell and shared UI ownership`() {
        val unexpectedPackages = productionScopes.values
            .flatMap { it.files }
            .mapNotNull { it.packagee?.name }
            .filter { it.startsWith("io.github.kwensiu.dpis.ui") }
            .filterNot(::isOwnedRootUiPackage)
            .toSet()

        assertTrue(
            unexpectedPackages.isEmpty(),
            "Root UI packages must stay in shell/shared UI ownership: $unexpectedPackages",
        )
    }

    @Test
    fun `source sets do not declare flavor-only runtime files`() {
        val misplacedFiles = sourceRoots.flatMap { (sourceSet, root) ->
            productionScopes.getValue(sourceSet).files.mapNotNull { file ->
                val packageName = file.packagee?.name.orEmpty()
                val path = file.path.replace(File.separatorChar, '/')
                val relativePath = path.substringAfter("/${root.replace('/', '/')}/", path)
                val declaration = FlavorDeclaration(
                    sourceSet,
                    packageName,
                    (file.classes().map { declaration -> declaration.name } + file.objects().map { declaration -> declaration.name }).toSet(),
                )
                declaration.takeIf(::isMisplacedFlavorDeclaration)?.let { "$sourceSet: $relativePath ($packageName)" }
            }
        }

        assertTrue(misplacedFiles.isEmpty(), "Flavor-only declarations must stay in their owning source set: $misplacedFiles")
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
                    packageParts.getOrNull(5) in setOf("appicon", "design", "dialog", "editor", "interop", "workspace")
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
    fun `runtime non UI does not depend on app UI`() {
        val forbiddenDependencies = productionScopes.values
            .flatMap { it.files }
            .filter { file ->
                val packageName = file.packagee?.name.orEmpty()
                packageName == "io.github.kwensiu.dpis.runtime" ||
                    packageName.startsWith("io.github.kwensiu.dpis.runtime.") &&
                    packageName != "io.github.kwensiu.dpis.runtime.ui" &&
                    !packageName.startsWith("io.github.kwensiu.dpis.runtime.ui.")
            }
            .flatMap { file ->
                file.imports.map { it.name }.filter(::isAppUiPackage).map { "${file.path}: $it" }
            }

        assertTrue(forbiddenDependencies.isEmpty(), "Runtime non-UI must not depend on app UI: $forbiddenDependencies")
    }

    @Test
    fun `runtime-owned UI dependencies stay within the recorded migration baseline`() {
        val actualDependencies = productionScopes.values
            .flatMap { it.files }
            .filter { file ->
                val packageName = file.packagee?.name.orEmpty()
                packageName == "io.github.kwensiu.dpis.runtime.ui" || packageName.startsWith("io.github.kwensiu.dpis.runtime.ui.")
            }
            .mapNotNull { file ->
                val imports = file.imports.map { it.name }.filter(::isFeatureUiPackage).toSet()
                imports.takeIf { it.isNotEmpty() }?.let { file.path to it }
            }
            .associate { (path, imports) ->
                path.replace(File.separatorChar, '/').substringAfter("/app/src/") to imports
            }

        assertEquals(
            knownRuntimeUiFeatureDependencies,
            actualDependencies,
            "Review runtime.ui → feature UI dependencies; remove repaired edges and record intentional exceptions",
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
