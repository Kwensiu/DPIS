package io.github.kwensiu.dpis.fonts.library.file

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

class FlutterTypefaceAssetResolverTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun catalogLookupFailureContinuesToPublishedCandidate() {
        val published = candidate("published.ttf", byteArrayOf(0, 1, 0, 0))
        val attempted = mutableListOf<File>()

        val resolved =
            FlutterTypefaceAssetResolver.resolveInDirectory(
                typefaceId = "font_f4",
                catalogLookup = { throw IOException("catalog unavailable") },
                temporaryDirectory = temporaryFolder.root,
                loadCandidate = { file, _ ->
                    attempted += file
                    if (file == published) Any() else null
                },
                publishedCandidates = sequenceOf(published),
            )

        assertNotNull(resolved)
        resolved!!.use { assertEquals(published, it.file) }
        assertEquals(listOf(published), attempted)
    }

    @Test
    fun skipsBrokenCatalogAndBadOrEmptyPublishedCandidatesBeforeFirstLoadableFallback() {
        val catalog = candidate("catalog.ttf", byteArrayOf(1, 2, 3, 4))
        val broken = candidate("broken.ttf", byteArrayOf(4, 3, 2, 1))
        val empty = candidate("empty.otf", ByteArray(0))
        val valid = candidate("valid.ttf", byteArrayOf(0, 1, 0, 0, 9))
        val later = candidate("later.ttf", byteArrayOf(5))
        val attempted = mutableListOf<File>()

        val resolved =
            FlutterTypefaceAssetResolver.resolve(
                typefaceId = "font_f4",
                catalogFile = catalog,
                publishedCandidates = sequenceOf(broken, empty, valid, later),
            ) { file, _ ->
                attempted += file
                if (file == valid) Any() else null
            }

        assertNotNull(resolved)
        resolved!!.use { assertEquals(valid, it.file) }
        assertEquals(listOf(catalog, broken, empty, valid), attempted)
    }

    @Test
    fun rejectsEveryCandidateAndLeavesNoReplacementForOriginalFont() {
        val catalog = candidate("catalog.ttf", byteArrayOf(1))
        val published = candidate("published.otf", byteArrayOf(2))
        val diagnostics = mutableListOf<String>()
        var attempts = 0

        val resolved =
            FlutterTypefaceAssetResolver.resolveWithDiagnostics(
                request =
                    FlutterTypefaceAssetResolver.CandidateRequest(
                        "font_f4",
                        catalog,
                        sequenceOf(published),
                    ),
                loadCandidate = { _, _ ->
                    attempts++
                    null
                },
                diagnosticLog = diagnostics::add,
            )

        assertNull(resolved)
        assertEquals(2, attempts)
        assertEquals(
            2,
            diagnostics.count {
                it.contains("stage=typeface-validation") && it.contains("result=rejected")
            },
        )
    }

    @Test
    fun selectedTtcFaceIdIsPreservedAcrossCatalogAndPublishedCandidates() {
        val twoFaces = candidate("two-faces.ttc", collection(byteArrayOf(0x11), byteArrayOf(0x22)))
        val threeFaces =
            candidate(
                "three-faces.ttc",
                collection(byteArrayOf(0x10), byteArrayOf(0x20), byteArrayOf(0x30)),
            )
        val loadedIndices = mutableListOf<Int>()
        val diagnostics = mutableListOf<String>()

        val resolved =
            FlutterTypefaceAssetResolver.resolveWithDiagnostics(
                request =
                    FlutterTypefaceAssetResolver.CandidateRequest(
                        "font_f4_ttc_2",
                        twoFaces,
                        sequenceOf(threeFaces),
                    ),
                loadCandidate = { file, index ->
                    loadedIndices += index
                    if ((file.readBytes()[28].toInt() and 0xFF) == 0x30) Any() else null
                },
                diagnosticLog = diagnostics::add,
                temporaryFilePolicy =
                    FlutterTypefaceAssetResolver.TemporaryFilePolicy(
                        temporaryFolder.root,
                    ),
            )

        assertNotNull(resolved)
        resolved!!.use { result ->
            assertEquals(0x30, result.file.readBytes()[28].toInt() and 0xFF)
        }
        assertEquals(listOf(0), loadedIndices)
        assertTrue(
            diagnostics.any {
                it.contains("source=catalog") &&
                    it.contains("path=${twoFaces.absolutePath}") &&
                    it.contains("stage=ttc-extract result=failed faceIndex=2")
            },
        )
        assertTrue(
            diagnostics.any {
                it.contains("source=published") &&
                    it.contains("path=${threeFaces.absolutePath}") &&
                    it.contains("stage=ttc-extract result=success faceIndex=2")
            },
        )
        assertTrue(diagnostics.any { it.contains("stage=temp-create result=success") })
        assertTrue(diagnostics.any { it.contains("stage=temp-write result=success") })
        assertTrue(
            diagnostics.any {
                it.contains("stage=typeface-validation") &&
                    it.contains("faceIndex=2") &&
                    it.contains("loaderFaceIndex=0") &&
                    it.contains("result=accepted")
            },
        )
    }

    @Test
    fun writesExtractedFaceIntoApplicationCacheDirectoryAndDeletesItOnClose() {
        val ttc = candidate("cache-face.ttc", collection(byteArrayOf(0x11), byteArrayOf(0x22)))
        val diagnostics = mutableListOf<String>()
        var extractedFile: File? = null

        val resolved =
            FlutterTypefaceAssetResolver.resolveWithDiagnostics(
                request =
                    FlutterTypefaceAssetResolver.CandidateRequest(
                        "font_f4_ttc_1",
                        ttc,
                        emptySequence(),
                    ),
                loadCandidate = { file, index ->
                    assertEquals(0, index)
                    assertEquals(temporaryFolder.root, file.parentFile)
                    assertEquals(0x22, file.readBytes()[28].toInt() and 0xFF)
                    extractedFile = file
                    Any()
                },
                diagnosticLog = diagnostics::add,
                temporaryFilePolicy =
                    FlutterTypefaceAssetResolver.TemporaryFilePolicy(
                        temporaryFolder.root,
                    ),
            )

        assertNotNull(resolved)
        assertTrue(extractedFile?.isFile == true)
        resolved!!.close()
        assertTrue(extractedFile?.exists() == false)
        assertTrue(
            diagnostics.any {
                it.contains("stage=temp-create result=success") &&
                    it.contains("path=${temporaryFolder.root.absolutePath}")
            },
        )
        assertTrue(diagnostics.any { it.contains("stage=temp-cleanup reason=resolved-close result=deleted") })
    }

    @Test
    fun prefersApplicationCacheWhenBothApplicationAndContextCachesExist() {
        val applicationCacheDirectory = temporaryFolder.newFolder("application-cache")
        val contextCacheDirectory = temporaryFolder.newFolder("context-cache")

        val selectedDirectory =
            FlutterTypefaceAssetResolver.selectTemporaryDirectory(
                applicationCacheDirectory = applicationCacheDirectory,
                contextCacheDirectory = contextCacheDirectory,
                diagnosticLog = {},
            )

        assertEquals(applicationCacheDirectory, selectedDirectory)
    }

    @Test
    fun usesApplicationAttachContextCacheWhenCurrentApplicationIsUnavailable() {
        val contextCacheDirectory = temporaryFolder.root
        val diagnostics = mutableListOf<String>()
        val selectedDirectory =
            FlutterTypefaceAssetResolver.selectTemporaryDirectory(
                applicationCacheDirectory = null,
                contextCacheDirectory = contextCacheDirectory,
                diagnosticLog = diagnostics::add,
            )

        assertEquals(contextCacheDirectory, selectedDirectory)
        assertTrue(
            diagnostics.any {
                it.contains("cache directory selected: source=context-fallback") &&
                    it.contains(contextCacheDirectory.absolutePath)
            },
        )

        val ttc = candidate("context-cache.ttc", collection(byteArrayOf(0x11), byteArrayOf(0x22)))
        val resolved =
            FlutterTypefaceAssetResolver.resolveWithDiagnostics(
                request =
                    FlutterTypefaceAssetResolver.CandidateRequest(
                        "font_f4_ttc_1",
                        ttc,
                        emptySequence(),
                    ),
                loadCandidate = { file, index ->
                    assertEquals(0, index)
                    assertEquals(contextCacheDirectory, file.parentFile)
                    assertEquals(0x22, file.readBytes()[28].toInt() and 0xFF)
                    Any()
                },
                diagnosticLog = diagnostics::add,
                temporaryFilePolicy =
                    FlutterTypefaceAssetResolver.TemporaryFilePolicy(selectedDirectory),
            )

        assertNotNull(resolved)
        resolved!!.use { assertTrue(it.file.parentFile == contextCacheDirectory) }
        assertTrue(diagnostics.any { it.contains("stage=temp-write result=success") })
        assertTrue(
            diagnostics.any {
                it.contains("stage=typeface-validation") && it.contains("result=accepted")
            },
        )
    }

    @Test
    fun missingContextCacheDirectoryContinuesToPublishedFallback() {
        val cacheDiagnostics = mutableListOf<String>()
        val selectedDirectory =
            FlutterTypefaceAssetResolver.selectTemporaryDirectory(
                applicationCacheDirectory = null,
                contextCacheDirectory = null,
                diagnosticLog = cacheDiagnostics::add,
            )
        val ttc = candidate("no-cache.ttc", collection(byteArrayOf(0x11), byteArrayOf(0x22)))
        val published = candidate("fallback.ttf", byteArrayOf(0, 1, 0, 0))
        val attempted = mutableListOf<File>()
        val diagnostics = mutableListOf<String>()

        val resolved =
            FlutterTypefaceAssetResolver.resolveWithDiagnostics(
                request =
                    FlutterTypefaceAssetResolver.CandidateRequest(
                        "font_f4_ttc_1",
                        ttc,
                        sequenceOf(published),
                    ),
                loadCandidate = { file, _ ->
                    attempted += file
                    if (file == published) Any() else null
                },
                diagnosticLog = diagnostics::add,
                temporaryFilePolicy =
                    FlutterTypefaceAssetResolver.TemporaryFilePolicy(selectedDirectory),
            )

        assertNotNull(resolved)
        resolved!!.use { assertEquals(published, it.file) }
        assertEquals(listOf(published), attempted)
        assertTrue(cacheDiagnostics.any { it.contains("cache directory selected: source=none path=none") })
        assertTrue(
            diagnostics.any {
                it.contains("stage=temp-create result=failed") &&
                    it.contains("exceptionMessage=application cache directory unavailable")
            },
        )
    }

    @Test
    fun temporaryFileCreationFailureLogsExceptionAndContinuesFallback() {
        val blockedDirectory = candidate("not-a-directory", byteArrayOf(1))
        val ttc = candidate("cache-face.ttc", collection(byteArrayOf(0x11), byteArrayOf(0x22)))
        val published = candidate("fallback.ttf", byteArrayOf(0, 1, 0, 0))
        val diagnostics = mutableListOf<String>()
        val attempted = mutableListOf<File>()

        val resolved =
            FlutterTypefaceAssetResolver.resolveWithDiagnostics(
                request =
                    FlutterTypefaceAssetResolver.CandidateRequest(
                        "font_f4_ttc_1",
                        ttc,
                        sequenceOf(published),
                    ),
                loadCandidate = { file, _ ->
                    attempted += file
                    if (file == published) Any() else null
                },
                diagnosticLog = diagnostics::add,
                temporaryFilePolicy = FlutterTypefaceAssetResolver.TemporaryFilePolicy(blockedDirectory),
            )

        assertNotNull(resolved)
        resolved!!.use { assertEquals(published, it.file) }
        assertEquals(listOf(published), attempted)
        assertTrue(
            diagnostics.any {
                it.contains("stage=temp-create result=failed") &&
                    it.contains("exceptionType=java.io.IOException") &&
                    it.contains("directory=${blockedDirectory.absolutePath}")
            },
        )
    }

    @Test
    fun typefaceValidationFailureDeletesExtractedCacheFile() {
        val ttc = candidate("cache-face.ttc", collection(byteArrayOf(0x11), byteArrayOf(0x22)))
        val diagnostics = mutableListOf<String>()

        val resolved =
            FlutterTypefaceAssetResolver.resolveWithDiagnostics(
                request =
                    FlutterTypefaceAssetResolver.CandidateRequest(
                        "font_f4_ttc_1",
                        ttc,
                        emptySequence(),
                    ),
                loadCandidate = { _, _ -> null },
                diagnosticLog = diagnostics::add,
                temporaryFilePolicy =
                    FlutterTypefaceAssetResolver.TemporaryFilePolicy(
                        temporaryFolder.root,
                    ),
            )

        assertNull(resolved)
        assertTrue(
            temporaryFolder.root
                .listFiles()
                .orEmpty()
                .none { it.name.endsWith(".ttf") },
        )
        assertTrue(
            diagnostics.any {
                it.contains("stage=temp-cleanup reason=validation-failed result=deleted")
            },
        )
    }

    @Test
    fun temporaryFileWriteFailureLogsExceptionCleansPartialFileAndPreservesNoReplacement() {
        val ttc = candidate("cache-face.ttc", collection(byteArrayOf(0x11), byteArrayOf(0x22)))
        val diagnostics = mutableListOf<String>()

        val resolved =
            FlutterTypefaceAssetResolver.resolveWithDiagnostics(
                request =
                    FlutterTypefaceAssetResolver.CandidateRequest(
                        "font_f4_ttc_1",
                        ttc,
                        emptySequence(),
                    ),
                loadCandidate = { _, _ -> Any() },
                diagnosticLog = diagnostics::add,
                temporaryFilePolicy =
                    FlutterTypefaceAssetResolver.TemporaryFilePolicy(temporaryFolder.root) { _, _ ->
                        throw IOException("cache write failed")
                    },
            )

        assertNull(resolved)
        assertTrue(
            diagnostics.any {
                it.contains("stage=temp-write result=failed") &&
                    it.contains("exceptionType=java.io.IOException") &&
                    it.contains("exceptionMessage=cache write failed")
            },
        )
        assertTrue(
            diagnostics.any {
                it.contains("stage=temp-cleanup reason=write-failed result=deleted")
            },
        )
        assertTrue(
            temporaryFolder.root
                .listFiles()
                .orEmpty()
                .none { it.name.endsWith(".ttf") },
        )
    }

    @Test
    fun overflowingRequestedFaceDoesNotUseFaceZero() {
        val collection = candidate("two-faces.ttc", collection(byteArrayOf(0x11), byteArrayOf(0x22)))
        var attempts = 0

        val resolved =
            FlutterTypefaceAssetResolver.resolve(
                typefaceId = "font_f4_ttc_2147483648",
                catalogFile = collection,
                publishedCandidates = sequenceOf(candidate("published.ttf", byteArrayOf(0, 1, 0, 0))),
            ) { _, _ ->
                attempts++
                Any()
            }

        assertNull(resolved)
        assertEquals(0, attempts)
    }

    @Test
    fun outOfRangeRequestedFaceDoesNotUseFaceZero() {
        val twoFaces = candidate("two-faces.ttc", collection(byteArrayOf(0x11), byteArrayOf(0x22)))
        val seen = mutableListOf<Int>()

        val resolved =
            FlutterTypefaceAssetResolver.resolve(
                typefaceId = "font_f4_ttc_2",
                catalogFile = twoFaces,
                publishedCandidates = emptySequence(),
            ) { file, _ ->
                seen += file.readBytes()[28].toInt() and 0xFF
                Any()
            }

        assertNull(resolved)
        assertEquals(emptyList<Int>(), seen)
    }

    @Test
    fun reportsLoaderExceptionTypeAndContinuesToPublishedFallback() {
        val catalog = candidate("catalog.ttf", byteArrayOf(0, 1, 0, 0))
        val published = candidate("published.ttf", byteArrayOf(0, 1, 0, 0))
        val later = candidate("later.ttf", byteArrayOf(0, 1, 0, 0))
        val attempted = mutableListOf<File>()
        val diagnostics = mutableListOf<String>()

        val resolved =
            FlutterTypefaceAssetResolver.resolveWithDiagnostics(
                request =
                    FlutterTypefaceAssetResolver.CandidateRequest(
                        "font_f4",
                        catalog,
                        sequenceOf(published, later),
                    ),
                loadCandidate = { file, _ ->
                    attempted += file
                    if (file == catalog) throw UnsupportedOperationException("unloadable candidate")
                    Any()
                },
                diagnosticLog = diagnostics::add,
            )

        assertNotNull(resolved)
        resolved!!.use { assertEquals(published, it.file) }
        assertEquals(listOf(catalog, published), attempted)
        assertTrue(
            diagnostics.any {
                it.contains("source=catalog") &&
                    it.contains("path=${catalog.absolutePath}") &&
                    it.contains("faceIndex=0 stage=attempt")
            },
        )
        assertTrue(
            diagnostics.any {
                it.contains("source=catalog") &&
                    it.contains("stage=typeface-validation") &&
                    it.contains("result=rejected") &&
                    it.contains("exceptionType=java.lang.UnsupportedOperationException")
            },
        )
        assertTrue(
            diagnostics.any {
                it.contains("source=published") &&
                    it.contains("path=${published.absolutePath}") &&
                    it.contains("stage=typeface-validation") &&
                    it.contains("result=accepted")
            },
        )
    }

    @Test
    fun logsEmptyCandidateAndKeepsCandidateSourcesDistinct() {
        val catalog = candidate("catalog.ttf", ByteArray(0))
        val published = candidate("published.ttf", byteArrayOf(0, 1, 0, 0))
        val diagnostics = mutableListOf<String>()

        val resolved =
            FlutterTypefaceAssetResolver.resolveWithDiagnostics(
                request =
                    FlutterTypefaceAssetResolver.CandidateRequest(
                        "font_f4",
                        catalog,
                        sequenceOf(published),
                    ),
                loadCandidate = { file, _ -> if (file == published) Any() else null },
                diagnosticLog = diagnostics::add,
            )

        assertNotNull(resolved)
        resolved!!.use { assertEquals(published, it.file) }
        assertTrue(
            diagnostics.any {
                it.contains("source=catalog") &&
                    it.contains("path=${catalog.absolutePath}") &&
                    it.contains("stage=signature-read result=success bytesRead=-1 format=standalone")
            },
        )
        assertTrue(
            diagnostics.any {
                it.contains("source=published") &&
                    it.contains("path=${published.absolutePath}") &&
                    it.contains("faceIndex=0 stage=attempt")
            },
        )
    }

    private fun candidate(
        name: String,
        bytes: ByteArray,
    ): File = File(temporaryFolder.root, name).apply { writeBytes(bytes) }

    private fun collection(vararg markers: ByteArray): ByteArray {
        val headerSize = 12 + markers.size * 4
        val sfntSize = 12 + 16 + 12
        val output = ByteArray(headerSize + sfntSize * markers.size)
        val buffer = ByteBuffer.wrap(output).order(ByteOrder.BIG_ENDIAN)
        buffer.putInt(0, 0x74746366)
        buffer.putInt(4, 0x00010000)
        buffer.putInt(8, markers.size)
        markers.forEachIndexed { index, marker ->
            val sfntOffset = headerSize + sfntSize * index
            buffer.putInt(12 + index * 4, sfntOffset)
            buffer.putInt(sfntOffset, 0x00010000)
            buffer.putShort(sfntOffset + 4, 1)
            buffer.putShort(sfntOffset + 6, 16)
            buffer.putShort(sfntOffset + 8, 0)
            buffer.putShort(sfntOffset + 10, 0)
            val record = sfntOffset + 12
            buffer.putInt(record, 0x68656164)
            buffer.putInt(record + 4, 0)
            buffer.putInt(record + 8, sfntOffset + 28)
            buffer.putInt(record + 12, 12)
            output[sfntOffset + 28] = marker.single()
        }
        return output
    }
}
