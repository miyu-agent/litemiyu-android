package io.github.miyu_agent.litemiyu.linux

import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.security.MessageDigest

/** 下载：续传、服务器不认 Range、校验值不对、取消再续、断网再续、只许 https。服务器是本机的 [TestServer]。 */
class DownloaderTest {
    private val dir: File = Files.createTempDirectory("lma-dl").toFile().canonicalFile
    private val server = TestServer()
    private val part = File(dir, "x.part")
    private val body = "根文件系统的内容 🐧 rootfs bytes\n".repeat(40_000).toByteArray() // 约 1.4 MB
    private val sha = sha256(body)
    private val url get() = server.base + "/rootfs.tar.gz"

    init {
        server.files["/rootfs.tar.gz"] = body
    }

    @After
    fun tearDown() {
        server.close()
        dir.deleteRecursively()
    }

    private fun failure(block: () -> Unit): InstallFailure {
        try {
            block()
        } catch (e: InstallFailure) {
            return e
        }
        fail("expected a failure")
        throw AssertionError()
    }

    private fun get(cancel: Cancel = Cancel(), expectedSha: String = sha, size: Long = body.size.toLong(), onProgress: (Long, Long) -> Unit = { _, _ -> }) =
        Downloader(allowHttp = true).download(url, part, size, expectedSha, cancel, onProgress)

    @Test
    fun freshDownloadIsVerified() {
        var last = 0L
        get { done, total ->
            assertEquals(body.size.toLong(), total)
            assertTrue(done >= last)
            last = done
        }
        assertEquals(body.size.toLong(), last)
        assertArrayEquals(body, part.readBytes())
        assertEquals(listOf("/rootfs.tar.gz -"), server.requests)
    }

    @Test
    fun partialDownloadResumesWithRange() {
        part.writeBytes(body.copyOf(500_000))
        get()
        assertArrayEquals(body, part.readBytes())
        assertEquals(listOf("/rootfs.tar.gz bytes=500000-"), server.requests)
    }

    @Test
    fun serverWithoutRangeStartsOver() {
        server.ranges = false
        part.writeBytes(body.copyOf(500_000))
        get()
        assertArrayEquals(body, part.readBytes())
        assertEquals(1, server.requests.size)
    }

    @Test
    fun wrongChecksumIsReportedAndThePartDeleted() {
        val e = failure { get(expectedSha = sha256("别的内容 🙃".toByteArray())) }
        assertEquals(FailureKind.CHECKSUM, e.kind)
        assertTrue(e.message!!, e.message!!.contains("sha256"))
        assertFalse(part.exists())
        assertEquals(1, server.requests.size)
    }

    @Test
    fun aCorruptPartFromBeforeIsDownloadedAgainFromScratch() {
        part.writeBytes(ByteArray(500_000) { 7 })
        get()
        assertArrayEquals(body, part.readBytes())
        assertEquals(listOf("/rootfs.tar.gz bytes=500000-", "/rootfs.tar.gz -"), server.requests)
    }

    @Test
    fun cancelKeepsThePartAndTheNextRunResumes() {
        val cancel = Cancel()
        val e = failure { get(cancel) { done, _ -> if (done > 300_000) cancel.cancel() } }
        assertEquals(FailureKind.CANCELLED, e.kind)
        val kept = part.length()
        assertTrue("kept $kept", kept in 300_001 until body.size)
        get()
        assertArrayEquals(body, part.readBytes())
        assertEquals("/rootfs.tar.gz bytes=$kept-", server.requests.last())
    }

    @Test
    fun aCancelBeforeStartingDoesNotConnect() {
        val cancel = Cancel().apply { cancel() }
        assertEquals(FailureKind.CANCELLED, failure { get(cancel) }.kind)
        assertEquals(emptyList<String>(), server.requests)
    }

    @Test
    fun aDroppedConnectionKeepsWhatArrivedAndResumes() {
        server.cutAfter = 200_000
        assertEquals(FailureKind.NETWORK, failure { get() }.kind)
        val kept = part.length()
        assertTrue("kept $kept", kept in 1..200_000)
        server.cutAfter = null
        get()
        assertArrayEquals(body, part.readBytes())
        assertEquals("/rootfs.tar.gz bytes=$kept-", server.requests.last())
    }

    @Test
    fun onlyHttpsUnlessTestsAllowIt() {
        val e = failure { Downloader().download(url, part, body.size.toLong(), sha, Cancel()) { _, _ -> } }
        assertEquals(FailureKind.NETWORK, e.kind)
        assertTrue(e.message!!, e.message!!.contains("only https"))
        assertEquals(emptyList<String>(), server.requests)
        val ftp = failure { Downloader(allowHttp = true).download("ftp://127.0.0.1/x", part, 1, sha, Cancel()) { _, _ -> } }
        assertEquals(FailureKind.NETWORK, ftp.kind)
    }

    @Test
    fun missingFileAndOversizedBodyAreFailures() {
        val missing = failure { Downloader(allowHttp = true).download(server.base + "/nope", part, 10, sha, Cancel()) { _, _ -> } }
        assertEquals(FailureKind.NETWORK, missing.kind)
        assertTrue(missing.message!!, missing.message!!.contains("404"))
        val big = failure { get(size = 1000) }
        assertEquals(FailureKind.CHECKSUM, big.kind)
        assertFalse(part.exists())
    }

    @Test
    fun aCompletePartNeedsNoRequest() {
        part.writeBytes(body)
        get()
        assertEquals(emptyList<String>(), server.requests)
    }

    @Test
    fun noSpaceIsRecognised() {
        assertTrue(Downloader.isNoSpace(java.io.IOException("write: ENOSPC (No space left on device)")))
        assertTrue(Downloader.isNoSpace(RuntimeException("wrapped", java.io.IOException("No space left on device"))))
        assertFalse(Downloader.isNoSpace(java.io.IOException("Permission denied")))
        assertEquals(FailureKind.NO_SPACE, Downloader.localFailure(part, java.io.IOException("ENOSPC")).kind)
    }

    companion object {
        fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    }
}
