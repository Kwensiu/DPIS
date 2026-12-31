package io.github.kwensiu.dpis.root

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class RootInstalledPackageResolverTest {
    @Test
    fun parsesThePackagesReportedForAnExplicitAndroidUser() {
        assertEquals(
            setOf("android", "com.android.chrome", "com.tencent.mm"),
            RootInstalledPackageResolver.parsePackageNames(
                "package:android\npackage:com.android.chrome\npackage:com.tencent.mm\n",
            ),
        )
    }

    @Test(timeout = 8_000)
    fun timedOutQueryPreventsNewProcessesWhileItsReaderIsStillBlocked() {
        val process = ProcessWithOpenPipe()
        try {
            assertNull(RootInstalledPackageResolver.resolve(0, 2_000) { process })
            assertTrue(process.pipeClosed.await(2, TimeUnit.SECONDS))

            repeat(3) {
                assertNull(RootInstalledPackageResolver.resolve(0, 2_000) {
                    error("Started another process while the previous pipe was still open")
                })
            }
        } finally {
            process.releaseReader.countDown()
        }
    }

    private class ProcessWithOpenPipe : Process() {
        private val readStarted = CountDownLatch(1)
        private val destroyed = CountDownLatch(1)
        val pipeClosed = CountDownLatch(1)
        val releaseReader = CountDownLatch(1)

        private val stdout = object : InputStream() {
            override fun read(): Int {
                readStarted.countDown()
                releaseReader.await()
                return -1
            }

            override fun close() {
                pipeClosed.countDown()
            }
        }

        override fun getOutputStream() = ByteArrayOutputStream()
        override fun getInputStream() = stdout
        override fun getErrorStream() = ByteArrayInputStream(ByteArray(0))

        override fun waitFor(timeout: Long, unit: TimeUnit): Boolean {
            check(readStarted.await(timeout, unit))
            return false
        }

        override fun waitFor(): Int {
            destroyed.await()
            return exitValue()
        }

        override fun exitValue(): Int {
            check(destroyed.count == 0L)
            return 0
        }

        override fun destroy() {
            destroyed.countDown()
        }

        override fun destroyForcibly(): Process {
            destroy()
            return this
        }
    }
}
