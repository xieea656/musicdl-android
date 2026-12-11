package top.xieea.musicdl.download

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ResumePlannerTest {

    @Test
    fun `missing part file starts from zero without range`() {
        val plan = ResumePlanner.initial(partLength = 0, knownTotal = 1000)
        assertEquals(0L, plan.offset)
        assertFalse(plan.append)
        assertFalse(plan.treatAsComplete)
        assertFalse(ResumePlanner.needsRangeHeader(plan))
    }

    @Test
    fun `partial part file resumes with a range request`() {
        val plan = ResumePlanner.initial(partLength = 400, knownTotal = 1000)
        assertEquals(400L, plan.offset)
        assertTrue(plan.append)
        assertFalse(plan.treatAsComplete)
        assertTrue(ResumePlanner.needsRangeHeader(plan))
    }

    @Test
    fun `complete part file needs no network request`() {
        val plan = ResumePlanner.initial(partLength = 1000, knownTotal = 1000)
        assertTrue(plan.treatAsComplete)
        val bigger = ResumePlanner.initial(partLength = 1200, knownTotal = 1000)
        assertTrue(bigger.treatAsComplete)
    }

    @Test
    fun `unknown total keeps the part file when present`() {
        val plan = ResumePlanner.initial(partLength = 123, knownTotal = 0)
        assertEquals(123L, plan.offset)
        assertTrue(plan.append)
        assertFalse(plan.treatAsComplete)
    }

    @Test
    fun `server honouring the range appends at the requested offset`() {
        val plan = ResumePlanner.onResponse(206, requestedOffset = 400, knownTotal = 1000, partLength = 400)
        assertEquals(ResumePlanner.ResponsePlan.Append(400), plan)
    }

    @Test
    fun `server ignoring the range restarts the download`() {
        assertEquals(
            ResumePlanner.ResponsePlan.Restart,
            ResumePlanner.onResponse(200, requestedOffset = 400, knownTotal = 1000, partLength = 400),
        )
    }

    @Test
    fun `range not satisfiable marks a complete part file as done`() {
        assertEquals(
            ResumePlanner.ResponsePlan.AlreadyComplete,
            ResumePlanner.onResponse(416, requestedOffset = 1000, knownTotal = 1000, partLength = 1000),
        )
    }

    @Test
    fun `range not satisfiable with a short part file restarts`() {
        assertEquals(
            ResumePlanner.ResponsePlan.Restart,
            ResumePlanner.onResponse(416, requestedOffset = 1000, knownTotal = 1000, partLength = 10),
        )
    }

    @Test
    fun `unexpected statuses restart`() {
        assertEquals(
            ResumePlanner.ResponsePlan.Restart,
            ResumePlanner.onResponse(404, requestedOffset = 0, knownTotal = 0, partLength = 0),
        )
    }
}
