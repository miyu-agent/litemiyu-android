package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.FakePeer
import io.github.miyu_agent.litemiyu.acp.json
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 提问的抽屉开着时停下（停止键和抽屉的「取消」、「正在工作」通知上的「停止」，都是 [Engine.cancel]；`/stop` 和右侧边栏的「全部停止」，
 * [stopEverything]；删会话，[deleteSession]）：两种先后都要对。
 * - 核心 9ea3000 起（主线 AF-1）：先发 `$/cancel_request` 收表单，再回这一句的 `cancelled`。
 * - 旧核心：机器忙时可能先回 `cancelled`、后收表单，或者干脆不收。
 * 应用自己停的时候抽屉当场收起（[Replies.cancelSession]，不等核心），所以哪种先后都一样：抽屉收了、不再出来，收表单迟到了也不另回什么，
 * 这一轮照「已中断」收尾，之后照常能说话。
 */
class EngineAskStopOrderTest {
    private enum class Order { WITHDRAW_FIRST, ANSWER_FIRST, NO_WITHDRAW }

    private val args = """{"questions":[{"question":"用哪种数据库？🗄","header":"数据库","options":[
          {"label":"SQLite (Recommended)","description":"单文件"},{"label":"PostgreSQL","description":"要另装服务"}]}]}"""

    private val form = """{"type":"object","properties":{
        "q1":{"type":"string","title":"数据库","description":"用哪种数据库？🗄","enum":["SQLite (Recommended)","PostgreSQL"]},
        "q1_other":{"type":"string","title":"数据库 (your own answer)","description":"用哪种数据库？🗄"}}}"""

    /** 发一句、核心问一题（ask_user 那一步 1/c1，提问的请求编号 41），等抽屉出来。交回 session/prompt 那一条。 */
    private fun EngineHarness.asking(peer: FakePeer): JSONObject {
        assertTrue(engine.send("问我一个问题🙂"))
        val prompt = peer.expect("session/prompt")
        awaitOpen("running") { it.running }
        peer.update(JSONObject().put("sessionUpdate", "tool_call").put("toolCallId", "1/c1").put("title", "ask_user").put("name", "ask_user")
            .put("kind", "other").put("status", "in_progress").put("rawInput", json(args)).toString())
        peer.request(41, "elicitation/create", json("""{"sessionId":"${EngineHarness.SID}","toolCallId":"1/c1","mode":"form",
            "message":"Please answer the following questions","requestedSchema":$form}"""))
        await("drawer", read = { engine.pending.value }) { it.size == 1 }
        return prompt
    }

    /** 应用回了提问的那一条：`cancel`（规范：这一轮被取消时开着的表单回 cancel）。 */
    private fun cancelledReply(peer: FakePeer) {
        val reply = peer.next()
        assertEquals(41, reply.getInt("id"))
        assertEquals("cancel", reply.getJSONObject("result").getString("action"))
    }

    /** 核心那头照 [order] 收尾：收表单、那一步交「没答」、回 `cancelled`。 */
    private fun EngineHarness.coreEnds(peer: FakePeer, prompt: JSONObject, order: Order) {
        val withdraw = { peer.notification("\$/cancel_request", json("""{"requestId":41}""")) }
        if (order == Order.WITHDRAW_FIRST) withdraw()
        peer.update(JSONObject().put("sessionUpdate", "tool_call_update").put("toolCallId", "1/c1").put("status", "completed")
            .put("content", JSONArray().put(JSONObject().put("type", "content").put("content", JSONObject().put("type", "text")
                .put("text", "\"用哪种数据库？🗄\" = (no answer)\nGo on with these answers in mind.\n")))).toString())
        peer.result(prompt.get("id"), json("""{"stopReason":"cancelled"}"""))
        if (order == Order.ANSWER_FIRST) withdraw()
    }

    /** 这一轮照「已中断」收尾、提问记成「取消了」、抽屉没有再出来、收表单迟到了也没有再回什么。 */
    private fun EngineHarness.endedCancelled(peer: FakePeer, order: Order) {
        val s = awaitOpen("cancelled ($order)") { !it.running && it.items.any { i -> i is ChatItem.Asked } && it.items.lastOrNull() is ChatItem.Footer }
        assertEquals("$order", AskRecord.Cancelled, s.items.filterIsInstance<ChatItem.Asked>().single().record)
        assertEquals("$order", TurnOutcome.Cancelled, (s.items.last() as ChatItem.Footer).outcome)
        peer.expectNothing()
        assertTrue("$order: drawer stays closed", engine.pending.value.isEmpty())
        await("not waiting ($order)", read = { engine.activity.value[EngineHarness.SID]?.waiting }) { it != true }
    }

    @Test
    fun stoppingTheTurnClosesTheDrawerAtOnceInEitherOrder() {
        for (order in Order.entries) harness { _ ->
            val peer = open()
            val prompt = asking(peer)
            engine.cancel()
            cancelledReply(peer)
            peer.expect("session/cancel")
            // 不等核心：抽屉当场收起
            assertTrue("$order", engine.pending.value.isEmpty())
            coreEnds(peer, prompt, order)
            endedCancelled(peer, order)
            // 没有卡住的一轮：接着能说话
            assertTrue(engine.send("接着说🙂"))
            peer.result(peer.expect("session/prompt").get("id"), json("""{"stopReason":"end_turn"}"""))
            awaitOpen("next turn done ($order)") { !it.running && it.items.count { i -> i is ChatItem.Footer } == 2 }
        }
    }

    @Test
    fun stopEverythingClosesTheDrawerAtOnceInEitherOrder() {
        for (order in Order.entries) harness { _ ->
            val peer = open()
            val prompt = asking(peer)
            engine.stopEverything(EngineHarness.SID)
            cancelledReply(peer)
            val all = peer.expect("_litemiyu/session/stop_all")
            assertTrue("$order", engine.pending.value.isEmpty())
            coreEnds(peer, prompt, order)
            peer.result(all.get("id"), json("""{"turn":true,"commands":0,"agents":0}"""))
            endedCancelled(peer, order)
            assertTrue(engine.send("接着说🙂"))
            peer.result(peer.expect("session/prompt").get("id"), json("""{"stopReason":"end_turn"}"""))
            awaitOpen("next turn done ($order)") { !it.running && it.items.count { i -> i is ChatItem.Footer } == 2 }
        }
    }

    @Test
    fun deletingTheSessionClosesTheDrawerInEitherOrder() {
        for (order in Order.entries) harness { _ ->
            val peer = open()
            val prompt = asking(peer)
            engine.deleteSession(EngineHarness.SID)
            cancelledReply(peer)
            peer.expect("session/cancel")
            assertTrue("$order", engine.pending.value.isEmpty())
            coreEnds(peer, prompt, order)
            peer.expect("session/close").let { peer.result(it.get("id"), JSONObject()) }
            peer.expect("session/delete").let { peer.result(it.get("id"), JSONObject()) }
            // 删的是正在看的：开一个新的
            val new = peer.expect("session/new")
            peer.result(new.get("id"), JSONObject().put("sessionId", NEW).put("configOptions", EngineHarness.OPTIONS))
            val s = awaitOpen("new session ($order)") { it.sessionId == NEW && it.status == SessionStatus.Open }
            assertNotEquals(EngineHarness.SID, s.sessionId)
            assertTrue("$order: drawer stays closed", engine.pending.value.isEmpty())
            assertTrue("$order", engine.allPending.value.isEmpty())
        }
    }

    private companion object {
        const val NEW = "01a23900-0000-7000-8000-0000000000cc"
    }
}
