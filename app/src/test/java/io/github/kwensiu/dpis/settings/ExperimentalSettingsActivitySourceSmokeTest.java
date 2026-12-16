package io.github.kwensiu.dpis.settings;

import io.github.kwensiu.dpis.R;
import io.github.kwensiu.dpis.SourceSmokeTestPaths;

import org.junit.Test;

import java.io.IOException;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public final class ExperimentalSettingsActivitySourceSmokeTest {
    @Test
    public void laboratoryExposesIndependentAgentAdapterControls() throws IOException {
        String source = read(
                "src/main/java/io/github/kwensiu/dpis/settings/ExperimentalSettingsActivity.kt");
        String content = read("src/main/java/io/github/kwensiu/dpis/settings/ui/ExperimentalSettingsContent.kt");
        String strings = read("src/main/res/values/strings.xml");

        assertTrue(source.contains("installExperimentalSettings()"));
        assertTrue(content.contains("SecondaryPageScaffold("));
        assertTrue(content.contains("R.string.settings_debug_agent_adapter_label"));
        assertTrue(content.contains("R.string.settings_mcp_agent_adapter_label"));
        assertTrue(content.contains("configStore.isDebugAgentAdapterEnabled"));
        assertTrue(content.contains("configStore.isMcpAgentAdapterEnabled"));
        assertTrue(strings.contains("settings_debug_agent_adapter_label"));
        assertTrue(strings.contains("settings_mcp_agent_adapter_label"));
        assertFalse(source.contains("ExperimentalSettingsStore"));
        assertFalse(content.contains("ExperimentalSettingsStore"));
    }

    private static String read(String relativePath) throws IOException {
        return SourceSmokeTestPaths.read(relativePath);
    }
}
