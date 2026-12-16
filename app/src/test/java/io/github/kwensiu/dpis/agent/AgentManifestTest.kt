package io.github.kwensiu.dpis.agent

import io.github.kwensiu.dpis.SourceSmokeTestPaths
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.ByteArrayInputStream
import javax.xml.parsers.DocumentBuilderFactory

class AgentManifestTest {
    @Test
    fun providerIsPrivateAndDeclaredOnlyInTheDebugManifestOverlay() {
        val debugManifest = SourceSmokeTestPaths.readRepositoryRoot("app/src/debug/AndroidManifest.xml")
        val legacyManifest = SourceSmokeTestPaths.readRepositoryRoot("app/src/legacy/AndroidManifest.xml")
        val mainManifest = SourceSmokeTestPaths.readRepositoryRoot("app/src/main/AndroidManifest.xml")
        val androidNamespace = "http://schemas.android.com/apk/res/android"
        val provider = parse(debugManifest).getElementsByTagName("provider").let { nodes ->
            (0 until nodes.length)
                .map { nodes.item(it) as Element }
                .single { it.getAttributeNS(androidNamespace, "name") == ".agent.AgentProvider" }
        }

        assertEquals("${'$'}{applicationId}.agent", provider.getAttributeNS(androidNamespace, "authorities"))
        assertEquals("false", provider.getAttributeNS(androidNamespace, "exported"))
        assertEquals("false", provider.getAttributeNS(androidNamespace, "grantUriPermissions"))
        assertEquals("", provider.getAttributeNS(androidNamespace, "permission"))
        assertFalse(mainManifest.contains(".agent.AgentProvider"))
        assertTrue(debugManifest.contains(".agent.AgentProvider"))
        assertFalse(legacyManifest.contains(".agent.AgentProvider"))
        assertFalse(SourceSmokeTestPaths.exists("src/release/AndroidManifest.xml"))
    }

    private fun parse(source: String) = DocumentBuilderFactory.newInstance().apply {
        isNamespaceAware = true
    }.newDocumentBuilder().parse(ByteArrayInputStream(source.toByteArray(Charsets.UTF_8)))
}
