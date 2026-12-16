package io.github.kwensiu.dpis.fonts.provider

import io.github.kwensiu.dpis.DpisApplication
import io.github.kwensiu.dpis.SourceSmokeTestPaths
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FileProviderSourceSmokeTest {
    @Test
    fun providerOnlyOpensSelectedFaceForCallingPackage() {
        val source = SourceSmokeTestPaths.read(
            "src/main/java/io/github/kwensiu/dpis/fonts/provider/FontFileProvider.kt",
        )
        val manifest = SourceSmokeTestPaths.read("src/main/AndroidManifest.xml")

        assertTrue(manifest.contains(".fonts.provider.FontFileProvider"))
        assertTrue(manifest.contains("\${applicationId}.fonts"))
        assertTrue(source.contains("Binder.getCallingUid()"))
        assertTrue(source.contains("getPackagesForUid(callingUid)"))
        assertTrue(source.contains("DpisApplication.getActiveHookConfigStore(context)"))
        assertFalse(source.contains("createPackageLifecycleConfigStore(context)"))
        assertTrue(source.contains("configStore.getTargetTypefaceId(it)"))
        assertTrue(source.contains("PATH_FACE"))
        assertTrue(source.contains("ParcelFileDescriptor.MODE_READ_ONLY"))
        assertTrue(source.contains("Font files are read-only"))
    }
}
