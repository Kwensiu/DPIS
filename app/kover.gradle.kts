import kotlinx.kover.gradle.plugin.dsl.CoverageUnit
import kotlinx.kover.gradle.plugin.dsl.KoverProjectExtension
import org.gradle.kotlin.dsl.configure

buildscript {
    val koverVersion = project.extensions
        .getByType<org.gradle.api.artifacts.VersionCatalogsExtension>()
        .named("libs")
        .findVersion("kover")
        .get()
        .requiredVersion
    repositories {
        mavenCentral()
    }
    dependencies {
        classpath("org.jetbrains.kotlinx:kover-gradle-plugin:$koverVersion")
    }
}

apply<kotlinx.kover.gradle.plugin.KoverGradlePlugin>()

private val koverCoreClasses = listOf(
    "io.github.kwensiu.dpis.viewport.ViewportTargetSpec",
    "io.github.kwensiu.dpis.viewport.ViewportModePolicy",
    "io.github.kwensiu.dpis.viewport.ViewportConfigurationScope",
    "io.github.kwensiu.dpis.viewport.ViewportLaneResolver",
    "io.github.kwensiu.dpis.viewport.ViewportPropertyProjection",
    "io.github.kwensiu.dpis.viewport.ViewportOverride",
    "io.github.kwensiu.dpis.viewport.TargetViewportWidthResolver",
    "io.github.kwensiu.dpis.viewport.PerAppDisplayOverrideCalculator",
    "io.github.kwensiu.dpis.viewport.DisplayOverridePipeline",
    "io.github.kwensiu.dpis.viewport.LaunchConfigurationFieldPolicy",
    "io.github.kwensiu.dpis.viewport.RelativeViewportOwnership",
    "io.github.kwensiu.dpis.updates.UpdateStateStore",
    "io.github.kwensiu.dpis.updates.UpdatePromptPolicy",
    "io.github.kwensiu.dpis.updates.ReleaseNotesCacheStore",
    "io.github.kwensiu.dpis.updates.UpdateByteFormatter",
    "io.github.kwensiu.dpis.updates.StartupDisclaimerStore",
    "io.github.kwensiu.dpis.updates.ReleaseNotesMarkdownLite",
    "io.github.kwensiu.dpis.updates.ReleaseNotesMarkdownRenderer",
    "io.github.kwensiu.dpis.updates.ReleaseNotesController",
    "io.github.kwensiu.dpis.updates.UpdateCoordinator",
    "io.github.kwensiu.dpis.updates.StartupUpdateCheckCoordinator",
    "io.github.kwensiu.dpis.updates.StartupUpdateCheckOnce",
    "io.github.kwensiu.dpis.templates.TemplateConfigValueAdapters",
    "io.github.kwensiu.dpis.templates.TemplateConfigSummaryFormatter",
    "io.github.kwensiu.dpis.templates.QuickTemplateTargetSelectionPolicy",
    "io.github.kwensiu.dpis.templates.QuickTemplateStore",
    "io.github.kwensiu.dpis.templates.ui.TemplateWorkspaceCoordinator*RouteState*",
    "io.github.kwensiu.dpis.templates.QuickTemplateSaveHandler",
    "io.github.kwensiu.dpis.templates.QuickTemplateApplyCoordinator",
    "io.github.kwensiu.dpis.templates.BatchScopeRequestCoordinator",
)

project.extensions.configure<KoverProjectExtension> {
    reports {
        filters {
            includes {
                classes(*koverCoreClasses.toTypedArray())
            }
        }

        variant("modernDebug") {
            verify {
                rule {
                    bound {
                        minValue.set(80)
                        coverageUnits.set(CoverageUnit.LINE)
                    }
                }
                rule {
                    bound {
                        minValue.set(70)
                        coverageUnits.set(CoverageUnit.BRANCH)
                    }
                }
            }
        }

        variant("legacyDebug") {
            verify {
                rule {
                    bound {
                        minValue.set(80)
                        coverageUnits.set(CoverageUnit.LINE)
                    }
                }
                rule {
                    bound {
                        minValue.set(70)
                        coverageUnits.set(CoverageUnit.BRANCH)
                    }
                }
            }
        }
    }
}
