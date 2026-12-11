package top.xieea.musicdl.download

import java.io.IOException
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import top.xieea.musicdl.storage.TargetStoreException

class DownloadErrorsTest {

    @Test
    fun `every error carries a non blank chinese and english message`() {
        val errors = listOf(
            DownloadErrors.pythonNotReady(),
            DownloadErrors.serviceUnavailable(),
            DownloadErrors.resolveFailed(""),
            DownloadErrors.networkError("https://example.com/a.mp3", 503, ""),
            DownloadErrors.incomplete(10, 100),
            DownloadErrors.storage("存储失败", "storage failed"),
            DownloadErrors.unknown(""),
        )
        errors.forEach { error ->
            assertTrue(error.zh.isNotBlank())
            assertTrue(error.en.isNotBlank())
            assertNotEquals(error.zh, error.en)
            assertTrue(error.oneLine.contains("/"))
        }
    }

    @Test
    fun `python not ready message names the engine`() {
        val error = DownloadErrors.pythonNotReady()
        assertTrue(error.zh.contains("Python"))
        assertTrue(error.en.contains("Python"))
    }

    @Test
    fun `storage exceptions keep their bilingual pair`() {
        val mapped = DownloadErrors.fromThrowable(TargetStoreException("保存失败", "save failed"))
        assertTrue(mapped.zh.contains("保存失败"))
        assertTrue(mapped.en.contains("save failed"))
    }

    @Test
    fun `http failures keep the status code and url`() {
        val mapped = DownloadErrors.fromThrowable(
            DownloadHttpException(403, "https://example.com/song.mp3", "HTTP 403 Forbidden"),
        )
        assertTrue(mapped.zh.contains("403"))
        assertTrue(mapped.en.contains("403"))
        assertTrue(mapped.en.contains("example.com"))
    }

    @Test
    fun `incomplete downloads keep both byte counts`() {
        val mapped = DownloadErrors.fromThrowable(DownloadIncompleteException(10, 100))
        assertTrue(mapped.zh.contains("10"))
        assertTrue(mapped.zh.contains("100"))
        assertTrue(mapped.en.contains("100"))
    }

    @Test
    fun `generic io and runtime errors are wrapped with their detail`() {
        val io = DownloadErrors.fromThrowable(IOException("boom"))
        assertTrue(io.zh.contains("boom"))
        assertTrue(io.en.contains("boom"))
        val runtime = DownloadErrors.fromThrowable(IllegalStateException("weird state"))
        assertTrue(runtime.zh.contains("weird state"))
        assertTrue(runtime.en.contains("weird state"))
    }

    @Test
    fun `resolve failures include the engine detail`() {
        val error = DownloadErrors.resolveFailed("catalogue says VIP only")
        assertTrue(error.zh.contains("catalogue says VIP only"))
        assertTrue(error.en.contains("catalogue says VIP only"))
        assertFalse(DownloadErrors.resolveFailed("").zh.isBlank())
    }
}
