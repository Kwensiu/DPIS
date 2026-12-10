package com.dpis.module.fonts.provider

import com.dpis.module.DpisApplication
import com.dpis.module.SourceSmokeTestPaths
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FileProviderSourceSmokeTest {
    @Test
    fun providerOnlyOpensSelectedFaceForCallingPackage() {
        val source = SourceSmokeTestPaths.read(
            "src/main/java/com/dpis/module/fonts/provider/FontFileProvider.kt",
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
