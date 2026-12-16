package io.github.kwensiu.dpis.runtime.font

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class X5WebViewFontHookInstallerTest {
    @Test
    fun classNotFoundInContextLoaderFallsBackToDefaultLookup() {
        val expected = DefaultLoaderFixture::class.java
        val contextLoader = rejectingLoader(expected.name, LinkageErrorKind.CLASS_NOT_FOUND)

        val actual =
            X5WebViewFontHookInstaller.findClassOptional(
                expected.name,
                contextLoader,
            ) { expected }

        assertSame(expected, actual)
    }

    @Test
    fun linkageErrorInContextLoaderSkipsOptionalRouteWithoutDefaultFallback() {
        val className = DefaultLoaderFixture::class.java.name
        val contextLoader = rejectingLoader(className, LinkageErrorKind.MISSING_DEPENDENCY)
        var defaultLookupCalled = false

        val actual =
            X5WebViewFontHookInstaller.findClassOptional(
                className,
                contextLoader,
            ) {
                defaultLookupCalled = true
                DefaultLoaderFixture::class.java
            }

        assertNull(actual)
        assertFalse(defaultLookupCalled)
    }

    @Test
    fun linkageErrorInDefaultLookupSkipsOptionalRoute() {
        val actual =
            X5WebViewFontHookInstaller.findClassOptional(
                "com.tencent.smtt.sdk.WebView",
                null,
            ) { throw NoClassDefFoundError("missing X5 dependency") }

        assertNull(actual)
    }

    private fun rejectingLoader(
        className: String,
        errorKind: LinkageErrorKind,
    ): ClassLoader =
        object : ClassLoader(null) {
            override fun loadClass(name: String, resolve: Boolean): Class<*> =
                if (name != className) {
                    super.loadClass(name, resolve)
                } else if (errorKind == LinkageErrorKind.CLASS_NOT_FOUND) {
                    throw ClassNotFoundException(name)
                } else {
                    throw NoClassDefFoundError("missing X5 dependency")
                }
        }

    private enum class LinkageErrorKind {
        CLASS_NOT_FOUND,
        MISSING_DEPENDENCY,
    }

    private class DefaultLoaderFixture
}
