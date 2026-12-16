package io.github.kwensiu.dpis.updates;

import io.github.kwensiu.dpis.SourceSmokeTestPaths;

import io.github.kwensiu.dpis.updates.StartupUpdateDownloadExecutor;

import static org.junit.Assert.assertTrue;

import java.io.IOException;

import org.junit.Test;

public class StartupUpdateDownloadExecutorSourceSmokeTest {
    @Test
    public void downloadExecutorDefinesCancellationAndProgressContracts() throws IOException {
        String source = read("src/main/java/io/github/kwensiu/dpis/updates/StartupUpdateDownloadExecutor.java");

        assertTrue(source.contains("final class StartupUpdateDownloadExecutor"));
        assertTrue(source.contains("interface Cancellation"));
        assertTrue(source.contains("interface Listener"));
        assertTrue(source.contains("void onConnectionOpened("));
        assertTrue(source.contains("void onProgress("));
        assertTrue(source.contains("void download(Uri downloadUri"));
        assertTrue(source.contains("DownloadCanceledException"));
    }

    private static String read(String relativePath) throws IOException {
        return SourceSmokeTestPaths.read(relativePath);
    }
}
