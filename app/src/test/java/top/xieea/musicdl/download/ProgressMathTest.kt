package top.xieea.musicdl.download

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProgressMathTest {

    @Test
    fun `percent is unknown with an unknown total`() {
        assertNull(ProgressMath.percent(10, 0))
        assertNull(ProgressMath.percent(10, -1))
    }

    @Test
    fun `percent is bounded between zero and hundred`() {
        assertEquals(0, ProgressMath.percent(0, 100))
        assertEquals(50, ProgressMath.percent(50, 100))
        assertEquals(100, ProgressMath.percent(100, 100))
        assertEquals(100, ProgressMath.percent(150, 100))
    }

    @Test
    fun `aggregate percent uses only tasks with a known total`() {
        val entries = listOf(50L to 100L, 25L to 100L, 999L to 0L)
        assertEquals(37, ProgressMath.aggregatePercent(entries))
    }

    @Test
    fun `aggregate percent is null when nothing is known or the list is empty`() {
        assertNull(ProgressMath.aggregatePercent(emptyList()))
        assertNull(ProgressMath.aggregatePercent(listOf(10L to 0L, 20L to 0L)))
    }

    @Test
    fun `aggregate percent clamps progress above the total`() {
        assertEquals(100, ProgressMath.aggregatePercent(listOf(500L to 100L)))
    }

    @Test
    fun `byte speed math handles zero and negative input`() {
        assertEquals(0L, ProgressMath.bytesPerSecond(0, 1000))
        assertEquals(0L, ProgressMath.bytesPerSecond(100, 0))
        assertEquals(1024L, ProgressMath.bytesPerSecond(1024, 1000))
        assertEquals(2048L, ProgressMath.bytesPerSecond(1024, 500))
    }

    @Test
    fun `kib per second conversion`() {
        assertEquals(0L, ProgressMath.speedKibPerSecond(0))
        assertEquals(1L, ProgressMath.speedKibPerSecond(1024))
        assertEquals(2L, ProgressMath.speedKibPerSecond(2048))
    }

    @Test
    fun `emit throttle respects the interval`() {
        assertTrue(ProgressMath.shouldEmit(1000, 0, 500))
        assertTrue(ProgressMath.shouldEmit(500, 0, 500))
        assertFalse(ProgressMath.shouldEmit(499, 0, 500))
        assertTrue(ProgressMath.shouldEmit(10, 0, 0))
    }
}
