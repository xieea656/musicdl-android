package top.xieea.musicdl.download

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import top.xieea.musicdl.core.model.DownloadStatus

class DownloadStateMachineTest {

    @Test
    fun `pause is allowed for queued and running tasks only`() {
        assertTrue(DownloadStateMachine.canPause(DownloadStatus.QUEUED))
        assertTrue(DownloadStateMachine.canPause(DownloadStatus.RUNNING))
        assertFalse(DownloadStateMachine.canPause(DownloadStatus.PAUSED))
        assertFalse(DownloadStateMachine.canPause(DownloadStatus.COMPLETED))
        assertFalse(DownloadStateMachine.canPause(DownloadStatus.CANCELED))
    }

    @Test
    fun `resume continues paused or interrupted tasks`() {
        assertTrue(DownloadStateMachine.canResume(DownloadStatus.PAUSED))
        assertTrue(DownloadStateMachine.canResume(DownloadStatus.INTERRUPTED))
        assertFalse(DownloadStateMachine.canResume(DownloadStatus.FAILED))
        assertFalse(DownloadStateMachine.canResume(DownloadStatus.RUNNING))
        assertFalse(DownloadStateMachine.canResume(DownloadStatus.COMPLETED))
    }

    @Test
    fun `retry restarts failed canceled or interrupted tasks`() {
        assertTrue(DownloadStateMachine.canRetry(DownloadStatus.FAILED))
        assertTrue(DownloadStateMachine.canRetry(DownloadStatus.CANCELED))
        assertTrue(DownloadStateMachine.canRetry(DownloadStatus.INTERRUPTED))
        assertFalse(DownloadStateMachine.canRetry(DownloadStatus.COMPLETED))
        assertFalse(DownloadStateMachine.canRetry(DownloadStatus.RUNNING))
    }

    @Test
    fun `cancel only applies to non terminal tasks`() {
        assertTrue(DownloadStateMachine.canCancel(DownloadStatus.QUEUED))
        assertTrue(DownloadStateMachine.canCancel(DownloadStatus.RUNNING))
        assertTrue(DownloadStateMachine.canCancel(DownloadStatus.PAUSED))
        assertFalse(DownloadStateMachine.canCancel(DownloadStatus.COMPLETED))
        assertFalse(DownloadStateMachine.canCancel(DownloadStatus.CANCELED))
    }

    @Test
    fun `state machine transitions cover the engine transitions`() {
        assertTrue(DownloadStateMachine.canTransition(DownloadStatus.QUEUED, DownloadStatus.RUNNING))
        assertTrue(DownloadStateMachine.canTransition(DownloadStatus.RUNNING, DownloadStatus.PAUSED))
        assertTrue(DownloadStateMachine.canTransition(DownloadStatus.RUNNING, DownloadStatus.COMPLETED))
        assertTrue(DownloadStateMachine.canTransition(DownloadStatus.RUNNING, DownloadStatus.FAILED))
        assertTrue(DownloadStateMachine.canTransition(DownloadStatus.RUNNING, DownloadStatus.INTERRUPTED))
        assertTrue(DownloadStateMachine.canTransition(DownloadStatus.PAUSED, DownloadStatus.QUEUED))
        assertTrue(DownloadStateMachine.canTransition(DownloadStatus.FAILED, DownloadStatus.QUEUED))
        assertFalse(DownloadStateMachine.canTransition(DownloadStatus.COMPLETED, DownloadStatus.RUNNING))
        assertFalse(DownloadStateMachine.canTransition(DownloadStatus.CANCELED, DownloadStatus.QUEUED))
    }

    @Test
    fun `terminal states have no outgoing transitions`() {
        assertEquals(emptySet<DownloadStatus>(), DownloadStateMachine.validTransitions(DownloadStatus.COMPLETED))
        assertEquals(emptySet<DownloadStatus>(), DownloadStateMachine.validTransitions(DownloadStatus.CANCELED))
        assertTrue(DownloadStateMachine.isClearable(DownloadStatus.COMPLETED))
        assertTrue(DownloadStateMachine.isClearable(DownloadStatus.CANCELED))
        assertFalse(DownloadStateMachine.isClearable(DownloadStatus.FAILED))
        assertFalse(DownloadStateMachine.isClearable(DownloadStatus.RUNNING))
    }

    @Test
    fun `every status is covered by the transition table`() {
        DownloadStatus.entries.forEach { status ->
            DownloadStateMachine.validTransitions(status)
        }
    }
}
