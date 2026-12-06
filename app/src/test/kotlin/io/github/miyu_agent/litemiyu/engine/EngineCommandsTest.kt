package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.FakePeer
import io.github.miyu_agent.litemiyu.acp.SessionInfo
import io.github.miyu_agent.litemiyu.acp.json
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 每个会话的命令（h102 第 3 条）：核心对已经开在这条连接上的会话再载入一次时只重放、不再报 `available_commands_update`
 * （核心 `cli/acp/session.rs` 的 `again`），应用载入时不清空、照这个会话上一次报的放回去，收到新的才换。还有：开着循环的会话内存里
 * 留的会话多了也不收（收了就是 session/close，循环跟着停）。
 */
class EngineCommandsTest {
    private val commands =
        """{"sessionUpdate":"available_commands_update","availableCommands":[
            {"name":"compact","description":"立即压缩上下文，后面可以写摘要的要求 🗜️","input":{"hint":"给摘要的要求"}},
            {"name":"clear","description":"清空上下文"},
            {"name":"loop","description":"循环执行","input":{"hint":"[[<间隔>] <要说的话> | off]"}}]}"""

    private fun FakePeer.endTurn(prompt: JSONObject) = result(prompt.get("id"), json("""{"stopReason":"end_turn"}"""))

    /** 甲一直在跑；再开 [Engine.KEEP] 个各说一句。开 s-1 时核心报命令，[s1] 再对 s-1 做点什么。交回收掉的那一个的编号。 */
    private fun EngineHarness.fill(peer: FakePeer, s1: () -> Unit = {}): String {
        assertTrue(engine.send("甲：一直在跑"))
        peer.expect("session/prompt")
        awaitOpen("a running") { it.running }
        var closed = ""
        val ids = (1..Engine.KEEP).map { "s-$it" }
        for (id in ids) {
            engine.newSession()
            val new = peer.expect("session/new")
            peer.result(new.get("id"), JSONObject().put("sessionId", id).put("configOptions", EngineHarness.OPTIONS))
            awaitOpen("open $id") { it.sessionId == id && it.status == SessionStatus.Open }
            if (id == "s-1") {
                peer.update(commands, id)
                awaitOpen("commands") { it.commands.size == 3 }
                s1()
            }
            if (id == ids.last()) {
                val close = peer.expect("session/close")
                closed = close.getJSONObject("params").getString("sessionId")
                peer.result(close.get("id"), JSONObject())
            }
            assertTrue(engine.send("说一句 $id 🙂"))
            peer.endTurn(peer.expect("session/prompt"))
            awaitOpen("done $id") { !it.running && it.sessionId == id }
        }
        return closed
    }

    @Test
    fun loadingAgainKeepsTheCommandsTheCoreReportedBefore() = harness { h ->
        run {
            val peer = open()
            assertEquals("s-1", fill(peer))
            assertTrue(engine.switchTo(SessionInfo("s-1", EngineHarness.WORK, null, null)))
            // 核心这一次只重放、回配置项，不报命令（again）
            val load = peer.expect("session/load")
            awaitOpen("loading s-1") { it.sessionId == "s-1" && it.replaying }
            assertEquals("载入时不清空", listOf("compact", "clear", "loop"), engine.open.value.commands.map { it.name })
            peer.update("""{"sessionUpdate":"agent_message_chunk","content":{"type":"text","text":"重放的一句🙂"}}""", "s-1")
            peer.result(load.get("id"), JSONObject().put("configOptions", EngineHarness.OPTIONS))
            val s = awaitOpen("s-1 loaded") { it.sessionId == "s-1" && it.status == SessionStatus.Open && !it.replaying }
            assertEquals(listOf("compact", "clear", "loop"), s.commands.map { it.name })
            // 收到新的才换（无功能的预设没有 loop）
            peer.update("""{"sessionUpdate":"available_commands_update","availableCommands":[{"name":"clear","description":"Clear context"}]}""", "s-1")
            awaitOpen("replaced") { it.commands.map { c -> c.name } == listOf("clear") }
        }
    }

    @Test
    fun aSessionWithALoopIsNotClosedWhenThereAreTooMany() = harness { h ->
        run {
            val peer = open()
            val closed = fill(peer) {
                val loop = """{"auto":false,"count":1,"every":60,"held":false,"id":"t1","next":1796403660600,"pace":"fixed","prompt":"看看 CI 有没有过 🚀"}"""
                peer.notification("_litemiyu/session/loop", json("""{"loop":$loop,"sessionId":"s-1"}"""))
                awaitOpen("loop") { it.loop != null }
            }
            assertEquals("开着循环的 s-1 不收，收下一个最久没用的", "s-2", closed)
        }
    }
}
