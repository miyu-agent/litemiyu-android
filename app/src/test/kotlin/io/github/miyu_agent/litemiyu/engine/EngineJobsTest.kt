package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.FakePeer
import io.github.miyu_agent.litemiyu.acp.Patch
import io.github.miyu_agent.litemiyu.acp.ProviderChange
import io.github.miyu_agent.litemiyu.acp.JobState
import io.github.miyu_agent.litemiyu.acp.SessionInfo
import io.github.miyu_agent.litemiyu.acp.json
import io.github.miyu_agent.litemiyu.platform.WorkNote
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 后台命令和子代理（docs/01 第十一节，docs/02 第十六节）：通知到了列表跟着变、不在看的会话也记对、「在不在忙」并进会话列表上的标记、
 * 停一个和全部停下各发什么、载入以后取一次。通知、回答的形状照帮手五十二在模拟器上对着真核心 3da0d17 存下的收发
 * （`h52/walk/jobs-3da0d17/transcript-a.txt`）。
 */
class EngineJobsTest {
    private val sid = EngineHarness.SID
    private val other = "01a23e9a-d1a8-7f58-ac98-801d444e96c1"
    private val cmd = "echo 开始🚀; for i in 1 2 3; do echo 第\${i}行🙂; done; sleep 30; echo 完成🎉"

    private fun item(job: String, state: String, label: String, ended: Long? = null, reason: String? = null, exit: Int? = null) =
        """{"command":"$cmd","endedAt":${ended ?: "null"},"exitCode":${exit ?: "null"},"job":"$job","kind":"command","label":"$label",
           "reason":${reason?.let { "\"$it\"" } ?: "null"},"signal":null,"startedAt":1796346665054,"state":"$state","title":"睡三十秒😴","tookMs":0}"""

    private fun agent(job: String, state: String, label: String) =
        """{"activity":{"tools":["read"],"working":true},"command":null,"endedAt":null,"exitCode":null,"fork":false,"job":"$job",
           "kind":"agent","label":"$label","reason":null,"session":"01a23e9b-2a4e-7d38-ada7-ccf9c458862e","signal":null,
           "startedAt":1796346686033,"state":"$state","title":"查测试🧪","tookMs":0}"""

    private fun list(items: List<String>, commands: Int, agents: Int, s: String = sid) =
        """{"jobs":[${items.joinToString(",")}],"omitted":0,"running":{"agents":$agents,"commands":$commands},"sessionId":"$s"}"""

    private fun FakePeer.jobs(changed: String, items: List<String>, commands: Int, agents: Int, s: String = sid) {
        val p = json(list(items, commands, agents, s)).put("changed", changed)
        notification("_litemiyu/session/jobs", p)
    }

    private fun EngineHarness.openWithJobs(providers: JSONObject = Walk.result("walk", "providers_list-empty")): FakePeer {
        extraCaps = mapOf("jobs" to 1)
        return open(providers)
    }

    @Test
    fun notificationsReplaceTheListAndTheBusyMarkFollowsIt() = harness { _ ->
        val peer = openWithJobs()
        peer.jobs("j1", listOf(item("j1", "running", "（运行中 0s）")), 1, 0)
        val got = await("listed", read = { engine.jobs.value }) { it.running == 1 }
        assertEquals("睡三十秒😴", got.jobs.single().title)
        assertEquals(cmd, got.jobs.single().command)
        // 一轮没在跑、只有后台命令在跑：会话算在忙（前台服务、唤醒锁、抽屉看它），「正在工作」的通知不带只停这一轮的「停止」
        val a = await("busy", read = { engine.activity.value[sid] }) { it?.jobs == 1 }!!
        assertFalse(a.running)
        assertTrue(a.busy)
        assertEquals(WorkNote(1, null, sid, turn = false), WorkNote.of(engine.activity.value))
        // 出错结束、另一条被停：整份换掉，在跑的没了，标记跟着没
        peer.jobs(
            "j2",
            listOf(item("j1", "failed", "（失败 · 退出码 2）", 1796346668206, "exited", 2), item("j2", "stopped", "（已停止）", 1796346668300, "stopped")),
            0, 0,
        )
        val ended = await("ended", read = { engine.jobs.value }) { it.running == 0 && it.jobs.size == 2 }
        assertEquals(JobState.FAILED, ended.jobs[0].state)
        assertEquals(2, ended.jobs[0].exitCode)
        assertEquals(JobState.STOPPED, ended.jobs[1].state)
        await("quiet", read = { engine.activity.value[sid] }) { it == null }
        assertNull(WorkNote.of(engine.activity.value))
        // 只是通知：应用自己不去取输出、不取列表（面板关着时一条请求都不发）
        peer.expectNothing()
    }

    @Test
    fun anotherSessionsJobsAreKeptOnItsOwnAndMarkedBusy() = harness { _ ->
        val peer = openWithJobs()
        // 不在内存里的会话的通知：先收下，记在那个会话上；正在看的这一份不变
        peer.jobs("j2", listOf(agent("j2", "running", "（运行中 0s）")), 0, 1, other)
        val a = await("other busy", read = { engine.activity.value[other] }) { it?.jobs == 1 }!!
        assertTrue(a.busy)
        assertFalse(a.running)
        assertEquals(0, engine.jobs.value.jobs.size)
        // 切过去：照编号载入，载入以后取一次列表（核心载入时不发通知）
        assertTrue(engine.switchTo(SessionInfo(other, EngineHarness.WORK, null, null)))
        // 离开的是一句话都没说过的空会话：关掉、删掉（docs/02 第十节）
        peer.expect("session/close").let { peer.result(it.get("id"), JSONObject()) }
        peer.expect("session/delete").let { peer.result(it.get("id"), JSONObject()) }
        peer.expect("session/load").let { peer.result(it.get("id"), JSONObject().put("configOptions", EngineHarness.OPTIONS)) }
        val ask = peer.expect("_litemiyu/session/jobs/list")
        assertEquals(other, ask.getJSONObject("params").getString("sessionId"))
        peer.result(ask.get("id"), json(list(listOf(agent("j2", "running", "（运行中 5s）")), 0, 1, other)))
        val shown = await("other listed", read = { engine.jobs.value }) { it.jobs.singleOrNull()?.label == "（运行中 5s）" }
        assertEquals(listOf("read"), shown.jobs.single().tools)
        assertTrue(shown.jobs.single().working)
    }

    @Test
    fun stoppingOneSendsTheJobAndAnEndedJobIsNotAnError() = harness { _ ->
        val peer = openWithJobs()
        val notes = Recorder(engine._jobNotes)
        engine.stopJob(sid, "j1")
        val stop = peer.expect("_litemiyu/session/jobs/stop")
        assertEquals("j1", stop.getJSONObject("params").getString("job"))
        assertEquals(sid, stop.getJSONObject("params").getString("sessionId"))
        // 停的那一刻它自己结束了：核心回「任务已结束」，不弹，重新取一次列表
        peer.error(stop.get("id"), -32600, "任务已结束", json("""{"reason":"job_ended"}"""))
        val again = peer.expect("_litemiyu/session/jobs/list")
        peer.result(again.get("id"), json(list(listOf(item("j1", "done", "（完成 3s）", 1796346668206, "exited", 0)), 0, 0)))
        await("refetched", read = { engine.jobs.value }) { it.jobs.singleOrNull()?.state == JobState.DONE }
        // 别的错照核心的原话交给界面
        engine.stopJob(sid, "j1")
        val bad = peer.expect("_litemiyu/session/jobs/stop")
        peer.error(bad.get("id"), -32603, "日志写不进去💥", json("""{"reason":"internal"}"""))
        assertEquals(JobNote.Failed("日志写不进去💥"), notes.next())
    }

    @Test
    fun stopEverythingSendsStopAllAndTheTurnEndsCancelled() = harness { _ ->
        val peer = openWithJobs()
        assertTrue(engine.send("放一条后台命令再写一段📝"))
        val p = peer.expect("session/prompt")
        awaitOpen("running") { it.running }
        peer.jobs("j1", listOf(item("j1", "running", "（运行中 0s）")), 1, 0)
        await("listed", read = { engine.jobs.value }) { it.running == 1 }
        engine.stopEverything(sid)
        // 全部停下只发 stop_all（这一轮由核心照 session/cancel 停，应用不另发 session/cancel）
        val all = peer.expect("_litemiyu/session/stop_all")
        assertEquals(sid, all.getJSONObject("params").getString("sessionId"))
        peer.result(p.get("id"), json("""{"stopReason":"cancelled","_meta":{"litemiyu":{"turn":3}}}"""))
        peer.jobs("j1", listOf(item("j1", "stopped", "（已停止）", 1796346668206, "stopped")), 0, 0)
        peer.result(all.get("id"), json("""{"turn":true,"commands":1,"agents":0}"""))
        await("stopped", read = { engine.jobs.value }) { it.running == 0 }
        awaitOpen("turn over") { !it.running }
        assertNull(await("quiet", read = { engine.activity.value[sid] }) { it == null })
    }

    @Test
    fun aStaleSessionWithJobsRunningIsNotReattached() = harness { _ ->
        val peer = openWithJobs()
        peer.jobs("j1", listOf(item("j1", "running", "（运行中 0s）")), 1, 0)
        await("listed", read = { engine.jobs.value }) { it.running == 1 }
        // 设置改过：会话过期。后台还有在跑的，发下一句时不重接（session/close 会停下它们），直接发
        engine.settings.update(ProviderChange("custom-2", baseUrl = Patch.Set("http://127.0.0.1:18961/v1")))
        peer.answer(peer.expect("_litemiyu/providers/update"), Walk.record("walk", "providers_update-url"))
        peer.answer(peer.expect("_litemiyu/providers/list"), Walk.record("walk", "providers_list-three"))
        awaitSettings("updated") { it.busy == null && it.note is Note.Updated }
        assertTrue(engine.send("接着说🙂"))
        val next = peer.expect("session/prompt")
        assertEquals(sid, next.getJSONObject("params").getString("sessionId"))
        peer.result(next.get("id"), json("""{"stopReason":"end_turn"}"""))
        awaitOpen("done") { !it.running }
    }

    @Test
    fun wokeLinesCarryTheirJobs() = harness { _ ->
        val peer = openWithJobs()
        peer.notification(
            "_litemiyu/session/woke",
            json("""{"sessionId":"$sid","state":"started","turn":7,"causes":[{"job":"j1","kind":"command","line":"后台命令已停止 · 睡三十秒😴","title":"睡三十秒😴"}]}"""),
        )
        val s = awaitOpen("woke") { it.running }
        val woke = s.items.filterIsInstance<ChatItem.Woke>().single()
        assertEquals(listOf("后台命令已停止 · 睡三十秒😴"), woke.lines)
        assertEquals(listOf("j1"), woke.jobs)
    }

    @Test
    fun aNewSessionShowsItsOwnEmptyListNotThePreviousOnes() = harness { _ ->
        val peer = openWithJobs()
        assertTrue(engine.send("放一条后台命令😴"))
        peer.result(peer.expect("session/prompt").get("id"), json("""{"stopReason":"end_turn"}"""))
        awaitOpen("done") { !it.running }
        peer.jobs("j1", listOf(item("j1", "running", "（运行中 0s）")), 1, 0)
        await("listed", read = { engine.jobs.value }) { it.running == 1 }
        // 开新会话：入口、面板跟着正在看的会话（新会话没有后台任务）；原来那个会话的照旧记着、照旧在忙
        engine.newSession()
        val new = peer.expect("session/new")
        peer.result(new.get("id"), JSONObject().put("sessionId", other).put("configOptions", EngineHarness.OPTIONS))
        awaitOpen("new open") { it.sessionId == other }
        await("new list", read = { engine.jobs.value }) { it.running == 0 && it.jobs.isEmpty() }
        assertTrue(engine.activity.value[sid]!!.busy)
    }
}
