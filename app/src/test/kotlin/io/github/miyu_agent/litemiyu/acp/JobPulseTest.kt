package io.github.miyu_agent.litemiyu.acp

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 子代理的两个新格（核心 db049de，帮手一百三十八实测的形状 h138/runs/r4-pulse）：在等模型多久、几条没读。 */
class JobPulseTest {
    private fun job(activity: String?) = JSONObject(
        """{"job":"j1","kind":"agent","title":"查日志😀","state":"running","startedAt":1000""" +
            (activity?.let { ""","activity":$it""" } ?: "") + "}",
    )

    @Test
    fun askingMsBecomesTheMomentTheRequestWentOut() {
        val j = Job.parse(job("""{"askingMs": 6496, "doing": null, "tokens": 0, "tool": null, "tools": [], "unread": 1, "working": true}"""), now = 100_000)!!
        assertEquals(100_000L - 6496, j.askingSince)
        assertEquals(1, j.unread)
    }

    @Test
    fun runningAToolHasNoAskingAndAllRead() {
        val j = Job.parse(job("""{"tokens": 1200, "tools": ["shell"], "unread": 0, "working": true}"""), now = 5)!!
        assertNull(j.askingSince)
        assertEquals(0, j.unread)
    }

    @Test
    fun anOldCoreOrADoneJobHasNeither() {
        val j = Job.parse(job(null))!!
        assertNull(j.askingSince)
        assertNull(j.unread)
    }
}
