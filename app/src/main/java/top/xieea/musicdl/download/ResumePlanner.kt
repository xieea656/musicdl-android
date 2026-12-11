package top.xieea.musicdl.download

/**
 * Decides how a download resumes after an interruption.
 *
 * A `.part` file is always kept when a task pauses or a network error happens.
 * On the next run the fresh URL is requested with a `Range: bytes=<offset>-`
 * header; servers that ignore the header (HTTP 200) restart the file, servers
 * that honour it (HTTP 206) append, and HTTP 416 means the part file is
 * useless and must be discarded.
 */
object ResumePlanner {

    /** What the client should send/do before making the first request. */
    data class InitialPlan(
        val offset: Long,
        val append: Boolean,
        val treatAsComplete: Boolean,
    )

    sealed interface ResponsePlan {
        /** Server accepted the range; append starting at [offset]. */
        data class Append(val offset: Long) : ResponsePlan

        /** Server ignored the range (HTTP 200) or the range was invalid: start over. */
        data object Restart : ResponsePlan

        /** The part file already contains everything the server has. */
        data object AlreadyComplete : ResponsePlan
    }

    fun initial(partLength: Long, knownTotal: Long): InitialPlan = when {
        partLength <= 0L -> InitialPlan(offset = 0L, append = false, treatAsComplete = false)
        knownTotal > 0L && partLength >= knownTotal ->
            InitialPlan(offset = partLength, append = false, treatAsComplete = true)
        else -> InitialPlan(offset = partLength, append = true, treatAsComplete = false)
    }

    fun needsRangeHeader(plan: InitialPlan): Boolean = plan.offset > 0L && !plan.treatAsComplete

    fun onResponse(
        statusCode: Int,
        requestedOffset: Long,
        knownTotal: Long,
        partLength: Long,
    ): ResponsePlan = when {
        statusCode == 206 -> ResponsePlan.Append(requestedOffset)
        statusCode == 200 -> ResponsePlan.Restart
        statusCode == 416 -> if (knownTotal > 0L && partLength >= knownTotal) {
            ResponsePlan.AlreadyComplete
        } else {
            ResponsePlan.Restart
        }
        else -> ResponsePlan.Restart
    }
}
