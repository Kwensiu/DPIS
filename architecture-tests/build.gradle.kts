plugins {
    alias(libs.plugins.kotlin.jvm)
}

kotlin {
    jvmToolchain(17)
    compilerOptions {
        allWarningsAsErrors.set(true)
        extraWarnings.set(true)
    }
}

tasks.test {
    useJUnitPlatform()
    systemProperty("repoRoot", rootProject.projectDir.absolutePath)
    inputs.files(
        fileTree("${rootProject.projectDir}/app/src/main/java") { include("**/*.kt") },
        fileTree("${rootProject.projectDir}/app/src/debug/java") { include("**/*.kt") },
        fileTree("${rootProject.projectDir}/app/src/modern/java") { include("**/*.kt") },
        fileTree("${rootProject.projectDir}/app/src/legacy/java") { include("**/*.kt") },
    ).withPropertyName("productionKotlinSources")
    inputs.property("repositoryRoot", rootProject.projectDir.absolutePath)
}

dependencies {
    testImplementation(libs.konsist)
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
}
