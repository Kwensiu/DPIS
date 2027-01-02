package io.github.kwensiu.dpis.settings.ui

import io.github.kwensiu.dpis.R
import io.github.kwensiu.dpis.diagnostics.DiagnosticPackageCache
import io.github.kwensiu.dpis.diagnostics.DpisLog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.nio.file.Files

class CacheManagementSessionTest {
    @Test
    fun anUnreadableCacheIsALoadFailureButAnEmptyDirectoryLoadsNormally() {
        val directory = Files.createTempDirectory("dpis-cache-list").toFile()
        try {
            val cache = DiagnosticPackageCache()
            assertTrue(cacheOperation("read snapshot") { cache.list(directory) }.getOrThrow().isEmpty())
            val occupied = directory.resolve("cache").apply { writeText("occupied") }
            val snapshot = cacheOperation("read snapshot") { cache.list(occupied) }
            assertTrue(snapshot.exceptionOrNull() is IOException)
            assertEquals("occupied", occupied.readText())
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun cacheFailureLogsOperationAndCauseAndLeavesTheCallerInControlOfFallback() {
        val errors = mutableListOf<String>()
        DpisLog.setAppLogSink { level, message ->
            if (level == "E" && message != null) errors.add(message)
        }
        try {
            val failure = IOException("disk unavailable")
            val snapshot = cacheOperation("read snapshot") { throw failure }
            assertSame(failure, snapshot.exceptionOrNull())
            assertEquals("previous", snapshot.getOrDefault("previous"))
            assertEquals(7, cacheOperation("read retention") { 7 }.getOrThrow())
            val message = errors.single()
            assertTrue(message, message.contains("read snapshot"))
            assertTrue(message, message.contains("IOException: disk unavailable"))
        } finally {
            DpisLog.setAppLogSink(null)
        }
    }

    @Test
    fun cacheFallbackDoesNotSwallowErrors() {
        val error = AssertionError("unexpected invariant failure")
        val thrown = assertThrows(AssertionError::class.java) {
            cacheOperation("clear") { throw error }
        }
        assertSame(error, thrown)
    }

    @Test
    fun cacheClearFailureTakesPriorityOverTheLegacyFontNotice() {
        assertEquals(
            R.string.cache_management_clear_failed,
            cacheClearMessage(cleared = false, hasLegacyPublicFontDebugCache = false),
        )
        assertEquals(
            R.string.cache_management_clear_failed,
            cacheClearMessage(cleared = false, hasLegacyPublicFontDebugCache = true),
        )
        assertEquals(
            R.string.settings_clear_cache_legacy_public_file_blocked,
            cacheClearMessage(cleared = true, hasLegacyPublicFontDebugCache = true),
        )
        assertEquals(
            R.string.settings_clear_cache_done,
            cacheClearMessage(cleared = true, hasLegacyPublicFontDebugCache = false),
        )
    }
}
