package io.github.kwensiu.dpis.diagnostics

import android.content.Context
import android.content.pm.PackageInfo
import android.os.Build
import io.github.kwensiu.dpis.BuildConfig
import java.io.File
import java.security.MessageDigest

internal data class BuildIdentity(
    val versionName: String,
    val versionCode: Long,
    val buildId: String,
    val buildNumber: Int,
    val buildTime: String,
    val gitCommit: String,
    val gitDirty: Boolean,
    val variant: String,
    val packageLastUpdateTime: Long,
    val apkPath: String,
    val apkSha256: String,
) {
    fun asDiagnosticText(): String = buildString {
        append("[build-identity]\n")
        appendLine("buildId: $buildId")
        appendLine("versionName: $versionName")
        appendLine("versionCode: $versionCode")
        appendLine("buildNumber: $buildNumber")
        appendLine("buildTime: $buildTime")
        appendLine("gitCommit: $gitCommit")
        appendLine("gitDirty: $gitDirty")
        appendLine("variant: $variant")
        appendLine("packageLastUpdateTime: $packageLastUpdateTime")
        appendLine("apkPath: $apkPath")
        appendLine("apkSha256: $apkSha256")
        appendLine("\n[runtime-package-identity]")
        appendLine("versionName: $versionName")
        appendLine("versionCode: $versionCode")
        appendLine("buildId: $buildId")
        appendLine("gitCommit: $gitCommit")
        appendLine("variant: $variant")
        appendLine("buildTime: $buildTime")
        appendLine("packageLastUpdateTime: $packageLastUpdateTime")
        appendLine("apkSha256: $apkSha256")
        appendLine()
    }

    companion object {
        fun collect(context: Context): BuildIdentity {
            val packageName = context.packageName
            val info: PackageInfo? = runCatching {
                context.packageManager.getPackageInfo(packageName, 0)
            }.getOrNull()
            val source = context.applicationInfo.sourceDir?.let(::File)
            return BuildIdentity(
                versionName = info?.versionName ?: BuildConfig.VERSION_NAME,
                versionCode = info?.let { packageInfo ->
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        packageInfo.longVersionCode
                    } else {
                        @Suppress("DEPRECATION")
                        packageInfo.versionCode.toLong()
                    }
                } ?: BuildConfig.VERSION_CODE.toLong(),
                buildId = BuildConfig.DPIS_BUILD_ID,
                buildNumber = BuildConfig.DPIS_BUILD_NUMBER,
                buildTime = BuildConfig.DPIS_BUILD_TIME,
                gitCommit = BuildConfig.DPIS_GIT_COMMIT,
                gitDirty = BuildConfig.DPIS_GIT_DIRTY,
                variant = BuildConfig.DPIS_BUILD_VARIANT,
                packageLastUpdateTime = info?.lastUpdateTime ?: 0L,
                apkPath = source?.absolutePath ?: "unknown",
                apkSha256 = source?.takeIf(File::isFile)?.let(::sha256) ?: "unavailable",
            )
        }

        private fun sha256(file: File): String = runCatching {
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    digest.update(buffer, 0, count)
                }
            }
            digest.digest().joinToString("") { "%02x".format(it) }
        }.getOrDefault("unavailable")
    }
}
