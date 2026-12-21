import java.time.Instant

plugins {
    alias(libs.plugins.agp.app)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kover)
    alias(libs.plugins.ksp)
    alias(libs.plugins.aboutlibraries)
    alias(libs.plugins.androidx.baselineprofile)
}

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

kover {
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
                        coverageUnits.set(kotlinx.kover.gradle.plugin.dsl.CoverageUnit.LINE)
                    }
                }
                rule {
                    bound {
                        minValue.set(70)
                        coverageUnits.set(kotlinx.kover.gradle.plugin.dsl.CoverageUnit.BRANCH)
                    }
                }
            }
        }

        variant("legacyDebug") {
            verify {
                rule {
                    bound {
                        minValue.set(80)
                        coverageUnits.set(kotlinx.kover.gradle.plugin.dsl.CoverageUnit.LINE)
                    }
                }
                rule {
                    bound {
                        minValue.set(70)
                        coverageUnits.set(kotlinx.kover.gradle.plugin.dsl.CoverageUnit.BRANCH)
                    }
                }
            }
        }
    }
}

private val appVersionName = "2.3.3" // x-release-please-version
private val defaultNdkVersion = "28.2.13676358"
private val defaultCmakeVersion = "3.22.1"

private fun readGradleOrEnv(name: String): String? {
    val gradleValue = project.findProperty(name)?.toString()?.trim()
    if (!gradleValue.isNullOrEmpty()) {
        return gradleValue
    }
    val envValue = System.getenv(name)?.trim()
    return if (envValue.isNullOrEmpty()) null else envValue
}

private fun readGradleOrEnvInt(name: String): Int? {
    val value = readGradleOrEnv(name) ?: return null
    return value.toIntOrNull()
        ?: throw GradleException("$name must be an integer: $value")
}

private fun readNativeToolchainOverride(name: String): String? {
    val gradleValue = project.findProperty(name)?.toString()?.trim()
    val envValue = System.getenv(name)?.trim()
    if (!gradleValue.isNullOrEmpty() && !envValue.isNullOrEmpty() && gradleValue != envValue) {
        throw GradleException(
            "$name is set by both Gradle property and environment variable with different values."
        )
    }
    return when {
        !gradleValue.isNullOrEmpty() -> gradleValue
        !envValue.isNullOrEmpty() -> envValue
        else -> null
    }
}

private val releaseStoreFilePath = readGradleOrEnv("DPIS_RELEASE_STORE_FILE")
private val releaseStorePassword = readGradleOrEnv("DPIS_RELEASE_STORE_PASSWORD")
private val releaseKeyAlias = readGradleOrEnv("DPIS_RELEASE_KEY_ALIAS")
private val releaseKeyPassword = readGradleOrEnv("DPIS_RELEASE_KEY_PASSWORD")

private val releaseSigningMissingKeys = buildList {
    if (releaseStoreFilePath.isNullOrEmpty()) add("DPIS_RELEASE_STORE_FILE")
    if (releaseStorePassword.isNullOrEmpty()) add("DPIS_RELEASE_STORE_PASSWORD")
    if (releaseKeyAlias.isNullOrEmpty()) add("DPIS_RELEASE_KEY_ALIAS")
    if (releaseKeyPassword.isNullOrEmpty()) add("DPIS_RELEASE_KEY_PASSWORD")
}

private val hasReleaseSigningConfig = releaseSigningMissingKeys.isEmpty()
private val releaseTasksRequested = gradle.startParameter.taskNames.any {
    val taskName = it.substringAfterLast(":")
    taskName == "renameReleaseApk" || taskName.endsWith("Release")
}
private val versionNameOverride = readGradleOrEnv("DPIS_VERSION_NAME")
private val versionCodeOverride = readGradleOrEnvInt("DPIS_VERSION_CODE")
private val resolvedNdkVersion = readNativeToolchainOverride("DPIS_NDK_VERSION") ?: defaultNdkVersion
private val resolvedCmakeVersion = readNativeToolchainOverride("DPIS_CMAKE_VERSION") ?: defaultCmakeVersion
private val cmakeCompilerLauncher = readNativeToolchainOverride("DPIS_CMAKE_COMPILER_LAUNCHER")
private val cmakeMakeProgram = readNativeToolchainOverride("DPIS_CMAKE_MAKE_PROGRAM")
if ((versionNameOverride == null) != (versionCodeOverride == null)) {
    throw GradleException("DPIS_VERSION_NAME and DPIS_VERSION_CODE must be set together.")
}
private val resolvedVersionName = versionNameOverride ?: appVersionName
private val resolvedVersionCode = versionCodeOverride ?: semVerToVersionCode(appVersionName)
private val debugBuildNumberFile = rootProject.file("build/dpis-debug-build-number.txt")
private val debugBuildNumber = if (gradle.startParameter.taskNames.any { it.contains("Debug") }) {
    debugBuildNumberFile.parentFile.mkdirs()
    val next = (debugBuildNumberFile.takeIf { it.isFile }?.readText()?.trim()?.toIntOrNull() ?: 0) + 1
    debugBuildNumberFile.writeText(next.toString())
    next
} else 0
private fun gitValue(vararg args: String): String = try {
    providers.exec {
        commandLine("git", *args)
    }.standardOutput.asText.get().trim().ifEmpty { "unknown" }
} catch (_: Exception) { "unknown" }
private val gitCommit = gitValue("rev-parse", "--short", "HEAD")
private val gitDirty = gitValue("status", "--porcelain").isNotEmpty()
private val buildVariant = "flavor-specific"
private val buildTime = Instant.now().toString()
private val debugVersionName = if (debugBuildNumber > 0) "$appVersionName-debug.r$debugBuildNumber" else resolvedVersionName
private val debugVersionCodeMax = 2_100_000_000
private val debugBuildNumberMax = 9_999
private val debugVersionCode = if (debugBuildNumber > 0) {
    require(debugBuildNumber <= debugBuildNumberMax) {
        "Debug build number must stay in 1..$debugBuildNumberMax: $debugBuildNumber"
    }
    val encoded = resolvedVersionCode.toLong() * 10_000L + debugBuildNumber
    require(encoded <= debugVersionCodeMax) {
        "Debug versionCode $encoded exceeds Android limit $debugVersionCodeMax " +
            "(base=$resolvedVersionCode, build=$debugBuildNumber)"
    }
    encoded.toInt()
} else {
    resolvedVersionCode
}
private val buildId = "$debugVersionName-$gitCommit"

abstract class RenameReleaseApkTask : DefaultTask() {
    @get:Internal
    abstract val sourceApk: RegularFileProperty

    @get:OutputFile
    abstract val targetApk: RegularFileProperty

    @TaskAction
    fun renameApk() {
        val source = sourceApk.get().asFile
        val target = targetApk.get().asFile

        if (!source.exists()) {
            if (target.exists()) {
                logger.lifecycle("Release APK already renamed: ${target.absolutePath}")
                return
            }
            throw GradleException("Release APK not found: ${source.absolutePath}")
        }

        target.parentFile?.mkdirs()
        if (target.exists() && !target.delete()) {
            throw GradleException("Failed to replace existing APK: ${target.absolutePath}")
        }

        source.copyTo(target, overwrite = true)
        logger.lifecycle("Release APK copied to: ${target.name}")
    }
}

private fun semVerToVersionCode(version: String): Int {
    // Release version codes use the semantic-version mapping; debug builds use
    // the encoded release base plus build number defined above.
    val parts = version.split(".")
    require(parts.size == 3) {
        "Version must use semantic versioning (major.minor.patch): $version"
    }

    val major = parts[0].toIntOrNull()
    val minor = parts[1].toIntOrNull()
    val patch = parts[2].toIntOrNull()
    require(major != null && minor != null && patch != null) {
        "Version segments must be numeric: $version"
    }
    require(major in 0..99 && minor in 0..99 && patch in 0..99) {
        "Version segments must stay in 0..99 for versionCode mapping: $version"
    }

    return major * 10_000 + minor * 100 + patch
}

kotlin {
    compilerOptions {
        allWarningsAsErrors.set(true)
        extraWarnings.set(true)
        // YukiHook's KotlinPoet output uses explicit public modifiers; generated
        // sources are outside this project's control and are excluded from -Werror.
        freeCompilerArgs.add("-Xwarning-level=REDUNDANT_VISIBILITY_MODIFIER:disabled")
    }
}

android {
    // Keep SDK, Java, packaging, and flavor conventions local while DPIS remains
    // a single-module app. If more Android modules appear, move these shared
    // defaults into a small convention plugin instead of duplicating them.
    namespace = "io.github.kwensiu.dpis"
    // Current AndroidX libraries require API 37 to compile; runtime targeting remains API 36.
    compileSdk = 37
    buildToolsVersion = "36.1.0"
    ndkVersion = resolvedNdkVersion

    flavorDimensions += "xposedApi"

    defaultConfig {
        applicationId = "io.github.kwensiu.dpis"
        minSdk = 26
        targetSdk = 36
        versionName = if (debugBuildNumber > 0) debugVersionName else resolvedVersionName
        versionCode = if (debugBuildNumber > 0) debugVersionCode else resolvedVersionCode
        buildConfigField("String", "DPIS_BUILD_ID", "\"$buildId\"")
        buildConfigField("String", "DPIS_BUILD_TIME", "\"$buildTime\"")
        buildConfigField("String", "DPIS_GIT_COMMIT", "\"$gitCommit\"")
        buildConfigField("boolean", "DPIS_GIT_DIRTY", gitDirty.toString())
        buildConfigField("int", "DPIS_BUILD_NUMBER", debugBuildNumber.toString())
        buildConfigField("String", "DPIS_BUILD_VARIANT", "\"$buildVariant\"")
        testInstrumentationRunner = "io.github.kwensiu.dpis.DpisTestRunner"
        buildConfigField(
            "String",
            "GITHUB_RELEASES_API_URL",
            "\"https://api.github.com/repos/Kwensiu/DPIS/releases\""
        )

        externalNativeBuild {
            cmake {
                arguments += "-DANDROID_STL=c++_static"
                if (cmakeCompilerLauncher != null) {
                    arguments += "-DCMAKE_C_COMPILER_LAUNCHER=$cmakeCompilerLauncher"
                    arguments += "-DCMAKE_CXX_COMPILER_LAUNCHER=$cmakeCompilerLauncher"
                }
                if (cmakeMakeProgram != null) {
                    arguments += "-DCMAKE_MAKE_PROGRAM=$cmakeMakeProgram"
                }
            }
        }
    }

    // AppLocaleManager changes the app's resource configuration at runtime, so
    // retain all translations in the base APK instead of language config APKs.
    bundle {
        language {
            enableSplit = false
        }
    }

    productFlavors {
        create("modern") {
            dimension = "xposedApi"
            proguardFiles("proguard-rules-modern.pro")
            buildConfigField("String", "DPIS_BUILD_VARIANT", "\"modern\"")
        }
        create("legacy") {
            dimension = "xposedApi"
            proguardFiles("proguard-rules-legacy.pro")
            buildConfigField("String", "DPIS_BUILD_VARIANT", "\"legacy\"")
        }
    }

    signingConfigs {
        create("release") {
            if (hasReleaseSigningConfig) {
                storeFile = file(releaseStoreFilePath!!)
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            // Android reflection baseline: Parcelable CREATOR, View inflation, enums.
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            signingConfig = if (hasReleaseSigningConfig) {
                signingConfigs["release"]
            } else {
                signingConfigs["debug"]
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    packaging {
        jniLibs {
            useLegacyPackaging = true
        }
        resources {
            // KSP emits both flavors' entry metadata as Java resources.
            merges += listOf("META-INF/xposed/*", "assets/xposed_init")
            excludes += "**"
        }
    }

    testOptions {
        unitTests.all {
            it.useJUnit()
            if (System.getenv("CI") == "true") {
                // Linux runners can retain enough Android test state to stall a long-lived worker.
                // Bound each worker's class count, while logging starts for actionable timeout evidence.
                it.forkEvery = 40
                it.maxHeapSize = "1024m"
                it.testLogging.events("started", "failed")
            }
        }
    }

    buildFeatures {
        buildConfig = true
        compose = true
    }

    lint {
        lintConfig = file("lint.xml")
        abortOnError = true
        warningsAsErrors = true
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = resolvedCmakeVersion
        }
    }
}

abstract class SyncNativeProxyAssetTask : DefaultTask() {
    @get:InputFiles
    abstract val sourceFiles: ConfigurableFileTree

    @get:OutputDirectory
    abstract val outputDirectory: DirectoryProperty

    @TaskAction
    fun syncNativeProxyAsset() {
        val output = outputDirectory.get().asFile
        if (output.exists()) {
            output.deleteRecursively()
        }
        sourceFiles.files.forEach { source ->
            val abi = source.parentFile.name
            val target = output.resolve("native/$abi/libdpis_native.so")
            target.parentFile.mkdirs()
            source.copyTo(target, overwrite = true)
        }
    }
}

androidComponents {
    onVariants(selector().all()) { variant ->
        val capitalizedName = variant.name.replaceFirstChar { char ->
            if (char.isLowerCase()) char.titlecase() else char.toString()
        }
        val syncNativeProxy = tasks.register<SyncNativeProxyAssetTask>(
            "sync${capitalizedName}NativeProxyAsset"
        ) {
            sourceFiles.setDir(layout.buildDirectory.dir("intermediates/cxx/${variant.name}"))
            sourceFiles.include("**/obj/*/libdpis_native.so")
            outputDirectory.set(layout.buildDirectory.dir("generated/assets/nativeProxy/${variant.name}"))
            dependsOn("externalNativeBuild${capitalizedName}")
        }
        variant.sources.assets?.addGeneratedSourceDirectory(syncNativeProxy) { it.outputDirectory }
    }
}

val renamedReleaseApkName = "DPIS_${resolvedVersionName}.apk"
val renamedLegacyApkName = "DPIS_${resolvedVersionName}_legacy.apk"

val renameReleaseApk: org.gradle.api.tasks.TaskProvider<RenameReleaseApkTask> =
    tasks.register("renameReleaseApk", RenameReleaseApkTask::class) {
    sourceApk.set(layout.buildDirectory.file("outputs/apk/modern/release/app-modern-release.apk"))
    targetApk.set(layout.buildDirectory.file("outputs/apk/modern/release/$renamedReleaseApkName"))
}

val renameLegacyApk: org.gradle.api.tasks.TaskProvider<RenameReleaseApkTask> =
    tasks.register("renameLegacyApk", RenameReleaseApkTask::class) {
    sourceApk.set(layout.buildDirectory.file("outputs/apk/legacy/release/app-legacy-release.apk"))
    targetApk.set(layout.buildDirectory.file("outputs/apk/legacy/release/$renamedLegacyApkName"))
}

tasks.register<Test>("testDebugUnitTest") {
    val modernTest = tasks.named<Test>("testModernDebugUnitTest").get()
    description = "Compatibility alias for filtered debug unit tests; runs modern debug unit tests."
    group = "verification"
    testClassesDirs = modernTest.testClassesDirs
    classpath = modernTest.classpath
    shouldRunAfter(modernTest)
}

tasks.register("testAllDebugUnitTests") {
    dependsOn("testModernDebugUnitTest", "testLegacyDebugUnitTest", ":architecture-tests:test")
}

tasks.named("check") {
    dependsOn(":architecture-tests:test")
}

tasks.configureEach {
    if (name == "assembleModernRelease" || name == "assembleRelease") {
        finalizedBy(renameReleaseApk)
    }
    if (name == "assembleLegacyRelease" || name == "assembleRelease") {
        finalizedBy(renameLegacyApk)
    }
}

if (releaseTasksRequested && !hasReleaseSigningConfig) {
    throw GradleException(
        "Release signing configuration is incomplete. Missing: "
                + releaseSigningMissingKeys.joinToString(", ")
    )
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime)
    baselineProfile(project(":baselineprofile"))
    implementation(libs.androidx.profileinstaller)
    platform(libs.yukihook.bom).apply {
        implementation(this)
        ksp(this)
    }
    implementation(libs.yukihook.core)
    ksp(libs.yukihook.compiler)
    "modernImplementation"(libs.yukihook.runtime.libxposed)
    "legacyImplementation"(libs.yukihook.runtime.xposed82)

    compileOnly(libs.libxposed.api)
    compileOnly(libs.legacy.xposed.api)
    implementation(libs.libxposed.service)
    implementation(libs.dexkit)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.recyclerview)
    implementation(libs.material)
    implementation(libs.markwon.core)
    implementation(platform(libs.compose.bom))
    implementation(libs.androidx.activity)
    implementation(libs.androidx.activity.compose)
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material3)
    implementation(libs.material.kolor)
    implementation(libs.aboutlibraries.compose.m3)
    implementation(libs.reorderable)
    implementation(libs.wear.compose.foundation)
    implementation(libs.wear.compose.material3)
    debugImplementation(libs.compose.ui.tooling)
    debugImplementation(libs.compose.ui.test.manifest)
    constraints {
        // AGP aligns AndroidTest runtime with the tested app. Match Espresso's
        // requirements for these existing transitives without adding dependencies to the APK.
        addProvider("debugRuntimeOnly", libs.errorprone.annotations)
        addProvider("debugRuntimeOnly", libs.androidx.concurrent.futures)
    }
    testImplementation(libs.junit4)
    testImplementation(libs.kotest.property)
    // Local JVM tests otherwise resolve Android's org.json stubs, which throw
    // for normal JSONObject mutations used by the backup codec.
    testImplementation(libs.json)
    testRuntimeOnly(libs.legacy.xposed.api)
    "testModernCompileOnly"(libs.libxposed.api)
    "testModernRuntimeOnly"(libs.libxposed.api)
    androidTestImplementation(platform(libs.compose.bom))
    androidTestImplementation(libs.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.androidx.test.runner)
}
