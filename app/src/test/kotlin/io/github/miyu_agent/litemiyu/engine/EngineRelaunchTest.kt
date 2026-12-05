package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.FakePeer
import io.github.miyu_agent.litemiyu.acp.json
import io.github.miyu_agent.litemiyu.engine.EngineHarness.Companion.OPTIONS
import io.github.miyu_agent.litemiyu.engine.EngineHarness.Companion.SID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Collections

/** 不出声地重起核心（换了语言以后，docs/02 第二十六节）：只在核心闲着时重起；重起的那一阵页面上一直是旧的内容、一直「已连接」，接回来以后接着用。 */
class EngineRelaunchTest {
    private fun EngineHarness.handshake(peer: FakePeer) {
        val init = peer.expect("initialize")
        peer.result(init.get("id"), json("""{"protocolVersion":1,"agentCapabilities":{"loadSession":true},
            "agentInfo":{"name":"litemiyu","version":"2026.12.0"},"authMethods":[]}"""))
    }

    private fun EngineHarness.oneTurn(peer: FakePeer, text: String, answer: String) {
        assertTrue(engine.send(text))
        val prompt = peer.expect("session/prompt")
        peer.update("""{"sessionUpdate":"agent_message_chunk","content":{"type":"text","text":${JSONObject.quote(answer)}}}""")
        peer.result(prompt.get("id"), json("""{"stopReason":"end_turn"}"""))
        awaitOpen("turn done") { !it.running && it.items.any { i -> i is ChatItem.Footer } }
    }

    @Test
    fun anIdleCoreIsRelaunchedQuietlyAndTheSessionComesBackInPlace() = harness(settingsVersion = null) { _ ->
        val peer = open()
        oneTurn(peer, "整理 /storage/emulated/0/LiteMiyu/笔记 里的文件📒", "好的，一共三个文件。")
        val before = engine.open.value
        val cores = Collections.synchronizedList(mutableListOf<CoreStatus>())
        val opens = Collections.synchronizedList(mutableListOf<OpenSession>())
        val watch = CoroutineScope(Dispatchers.Unconfined)
        watch.launch { engine.core.collect { cores += it } }
        watch.launch { engine.open.collect { opens += it } }

        val second = FakePeer()
        queue(second)
        assertTrue(runBlocking { engine.relaunchQuietly() })
        // 重起的这一阵发的话排着，接回来以后接着发
        assertTrue(engine.send("接着说"))
        handshake(second)
        val load = second.expect("session/load")
        assertEquals(SID, load.getJSONObject("params").getString("sessionId"))
        // 在重放：页面上还是原来的内容，不是「正在载入」
        val during = engine.open.value
        assertEquals(before.items.size, during.items.size)
        assertFalse(during.replaying)
        second.update("""{"sessionUpdate":"user_message_chunk","content":{"type":"text","text":"整理 /storage/emulated/0/LiteMiyu/笔记 里的文件📒"}}""")
        second.update("""{"sessionUpdate":"agent_message_chunk","content":{"type":"text","text":"Okay, three files in total."}}""")
        second.result(load.get("id"), JSONObject().put("configOptions", OPTIONS))
        // 接回来以后排着的那句接着发给新的核心
        val prompt = second.expect("session/prompt")
        assertEquals("接着说", prompt.getJSONObject("params").getJSONArray("prompt").getJSONObject(0).getString("text"))
        val after = awaitOpen("back in place") { it.running && it.items.any { i -> i is ChatItem.Answer && "three files" in i.block.toString() } }
        watch.cancel()
        assertEquals(SID, after.sessionId)
        assertEquals(SessionStatus.Open, after.status)
        // 一直是「已连接」，不出「正在启动」；页面上没有哪一刻是「正在载入」、没有哪一刻是空的
        assertTrue("$cores", cores.all { it is CoreStatus.Ready })
        assertTrue(opens.none { it.replaying || it.status != SessionStatus.Open || it.items.isEmpty() })
        second.result(prompt.get("id"), json("""{"stopReason":"end_turn"}"""))
    }

    @Test
    fun aRunningTurnIsNeverInterrupted() = harness(settingsVersion = null) { _ ->
        val peer = open()
        assertTrue(engine.send("SCENE-SLOW 慢慢做"))
        val prompt = peer.expect("session/prompt")
        awaitOpen("running") { it.running }
        assertFalse(runBlocking { engine.relaunchQuietly() })
        peer.expectNothing()
        peer.update("""{"sessionUpdate":"agent_message_chunk","content":{"type":"text","text":"做完了✅"}}""")
        peer.result(prompt.get("id"), json("""{"stopReason":"end_turn"}"""))
        awaitOpen("done") { !it.running }
        // 闲下来以后才重起
        val second = FakePeer()
        queue(second)
        assertTrue(runBlocking { engine.relaunchQuietly() })
        handshake(second)
        second.expect("session/load")
    }

    @Test
    fun aBackgroundJobOrAgentStillRunningWaits() = harness { _ ->
        extraCaps = mapOf("jobs" to 1)
        val peer = open()
        val running = """{"jobs":[{"activity":{"tools":["read"],"working":true},"command":null,"endedAt":null,"exitCode":null,"fork":false,
            "job":"a1","kind":"agent","label":"（运行中 3s）","reason":null,"session":"01a23e9b-2a4e-7d38-ada7-ccf9c458862e","signal":null,
            "startedAt":1796346686033,"state":"running","title":"查 /storage/emulated/0/LiteMiyu 的测试🧪","tookMs":0}],
            "omitted":0,"running":{"agents":1,"commands":0},"sessionId":"$SID"}"""
        peer.notification("_litemiyu/session/jobs", json(running).put("changed", "a1"))
        await("busy", read = { engine.activity.value[SID] }) { it?.jobs == 1 }
        // 一轮没在跑，但子代理在跑：等
        assertFalse(runBlocking { engine.relaunchQuietly() })
        peer.expectNothing()
        val done = running.replace("\"state\":\"running\"", "\"state\":\"done\"").replace("\"agents\":1", "\"agents\":0")
        peer.notification("_litemiyu/session/jobs", json(done).put("changed", "a1"))
        await("quiet", read = { engine.activity.value[SID] }) { it == null }
        val second = FakePeer()
        queue(second)
        assertTrue(runBlocking { engine.relaunchQuietly() })
        second.expect("initialize")
    }
}
