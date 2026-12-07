package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.FakePeer
import io.github.miyu_agent.litemiyu.acp.SessionPreset
import io.github.miyu_agent.litemiyu.acp.json
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.launch
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Collections

/**
 * 会话中换预设、`/new <预设名>`（docs/01 第二十五、二十六节）。假对端说的话照核心 2eab856 的真实收发（帮手一百一十四 `h114/walk/head.jsonl`）：
 * 三种回答、问了以后「确认」「压缩并切换」「取消」、换成了的通知、出错；旧的核心（没有能力号）时什么都不发。
 */
class EnginePresetsTest {
    private val commands =
        """{"sessionUpdate":"available_commands_update","availableCommands":[
            {"name":"compact","description":"压缩上下文","input":{"hint":"对摘要的要求（可以不写）"}},{"name":"clear","description":"清空上下文"}]}"""
    private val ask = json("""{"ask":{"choices":["确认","压缩并切换","取消"],"text":"会话中切换预设会导致缓存断裂，确认要继续吗？"},"changed":false}""")
    private val bare = """{"id":"bare","name":"无功能","state":"same"}"""

    private fun FakePeer.endTurn(prompt: JSONObject) = result(prompt.get("id"), json("""{"stopReason":"end_turn"}"""))

    private fun EngineHarness.notes(): MutableList<PresetNote> {
        val got = Collections.synchronizedList(mutableListOf<PresetNote>())
        @Suppress("OPT_IN_USAGE")
        GlobalScope.launch(start = CoroutineStart.UNDISPATCHED) { engine.presets.notes.collect { got += it } }
        return got
    }

    /** 核心换成了：先发通知，再回答（照真实收发的先后）。 */
    private fun FakePeer.switched(request: JSONObject, default: Boolean) {
        notification("_litemiyu/session/preset", json("""{"preset":$bare,"said":"预设已换成「无功能」","sessionId":"${EngineHarness.SID}"}"""))
        result(request.get("id"), json("""{"changed":true,"default":$default,"preset":$bare,"said":"预设已换成「无功能」"}"""))
    }

    private fun EngineHarness.spoke(peer: FakePeer) {
        peer.update(commands)
        awaitOpen("commands") { it.commands.size == 2 }
        assertTrue(engine.send("你好🙂 说一大段"))
        peer.endTurn(peer.expect("session/prompt"))
        awaitOpen("done") { !it.running && it.items.isNotEmpty() }
    }

    @Test
    fun askedThenConfirmedSwitchesAndSetsTheDefault() = harness { h ->
        run {
            extraCaps = mapOf("presets" to 2)
            newSessionMeta = json("""{"litemiyu":{"preset":{"id":"full","name":"全部功能","state":"same"}}}""")
            val peer = open()
            val notes = notes()
            spoke(peer)
            engine.switchPreset("bare", default = true)
            val firstReq = peer.expect("_litemiyu/session/preset")
            val first = firstReq.getJSONObject("params")
            assertEquals("bare", first.getString("preset"))
            assertEquals("ask", first.getString("how"))
            assertTrue(first.getBoolean("default"))
            peer.result(firstReq.get("id"), ask)
            val a = await("ask", read = { engine.presets.ask.value }) { it != null }!!
            assertEquals("会话中切换预设会导致缓存断裂，确认要继续吗？", a.text)
            assertEquals(listOf("确认", "压缩并切换", "取消"), a.choices)
            assertNull(engine.presets.work.value)
            // 「确认」：再发一次 now
            engine.answerPresetAsk(0)
            val now = peer.expect("_litemiyu/session/preset")
            assertEquals("now", now.getJSONObject("params").getString("how"))
            peer.switched(now, default = true)
            val s = awaitOpen("switched") { it.preset?.id == "bare" }
            assertEquals(SessionPreset("bare", "无功能", "same"), s.preset)
            // 正文里一行旁白（核心给的字），暗字的系统说明
            val line = awaitOpen("said") { o -> o.items.any { it is ChatItem.Notice && it.text == "预设已换成「无功能」" } }
                .items.filterIsInstance<ChatItem.Notice>().single { it.text == "预设已换成「无功能」" }
            assertEquals(NoticeKind.INFO, line.kind)
            await("note", read = { notes.toList() }) { it.contains(PresetNote.DefaultSet("无功能", switched = true)) }
            assertNull(engine.presets.ask.value)
            assertNull(engine.presets.work.value)
        }
    }

    @Test
    fun cancelSendsNothing() = harness { h ->
        run {
            extraCaps = mapOf("presets" to 2)
            val peer = open()
            spoke(peer)
            engine.switchPreset("bare", default = false)
            val r1 = peer.expect("_litemiyu/session/preset")
            peer.result(r1.get("id"), ask)
            await("ask", read = { engine.presets.ask.value }) { it != null }
            engine.answerPresetAsk(2)
            await("closed", read = { engine.presets.ask.value }) { it == null }
            peer.expectNothing()
        }
    }

    @Test
    fun compactThenSwitchOnlyAfterTheCompactionWorked() = harness { h ->
        run {
            extraCaps = mapOf("presets" to 2)
            val peer = open()
            spoke(peer)
            // 压成了：先 /compact，结果带 notice.result = compacted，这一轮结束以后才发 now
            engine.switchPreset("bare", default = false)
            val r2 = peer.expect("_litemiyu/session/preset")
            peer.result(r2.get("id"), ask)
            await("ask", read = { engine.presets.ask.value }) { it != null }
            engine.answerPresetAsk(1)
            val compact = peer.expect("session/prompt")
            assertEquals("/compact", compact.getJSONObject("params").getJSONArray("prompt").getJSONObject(0).getString("text"))
            assertTrue(await("compacting", read = { engine.presets.work.value }) { it != null }!!.compacting)
            peer.update("""{"sessionUpdate":"agent_message_chunk","content":{"type":"text","text":"上下文已压缩"},
                "_meta":{"litemiyu":{"notice":{"command":"compact","result":"compacted","before":98000,"after":12000}}}}""")
            peer.expectNothing(200)
            peer.endTurn(compact)
            val now = peer.expect("_litemiyu/session/preset")
            assertEquals("now", now.getJSONObject("params").getString("how"))
            assertFalse(now.getJSONObject("params").getBoolean("default"))
            peer.switched(now, default = false)
            awaitOpen("switched") { it.preset?.id == "bare" }

            // 没压成（没有可压缩的内容）：不换，同终端
            engine.switchPreset("full", default = false)
            val r3 = peer.expect("_litemiyu/session/preset")
            peer.result(r3.get("id"), ask)
            await("ask again", read = { engine.presets.ask.value }) { it != null }
            engine.answerPresetAsk(1)
            val again = peer.expect("session/prompt")
            peer.update("""{"sessionUpdate":"agent_message_chunk","content":{"type":"text","text":"没有执行：没有可压缩的内容"},
                "_meta":{"litemiyu":{"notice":{"command":"compact","result":"nothing_to_compact"}}}}""")
            peer.endTurn(again)
            peer.expectNothing()
            assertNull(await("idle", read = { engine.presets.work.value }) { it == null })
        }
    }

    @Test
    fun aRunningTurnShowsWaitingAndTheSameOneOnlySetsTheDefault() = harness { h ->
        run {
            extraCaps = mapOf("presets" to 2)
            val peer = open()
            val notes = notes()
            assertTrue(engine.send("一直在跑🏃"))
            val prompt = peer.expect("session/prompt")
            awaitOpen("running") { it.running }
            engine.switchPreset("bare", default = true)
            val held = peer.expect("_litemiyu/session/preset")
            // 核心等这一轮结束才回：页面照 waiting 写「这一轮结束以后切换」
            assertTrue(await("waiting", read = { engine.presets.work.value }) { it != null }!!.waiting)
            peer.endTurn(prompt)
            // 选的就是现在用的：不换，default 为真的照样记成默认
            peer.result(held.get("id"), json("""{"changed":false,"default":true,"preset":$bare,"said":null}"""))
            await("note", read = { notes.toList() }) { it.contains(PresetNote.DefaultSet("无功能", switched = false)) }
            await("done", read = { engine.presets.work.value }) { it == null }
            assertFalse(engine.open.value.items.any { it is ChatItem.Notice })
        }
    }

    @Test
    fun errorsAndDefaultErrorsAreSaidInTheCoresWords() = harness { h ->
        run {
            extraCaps = mapOf("presets" to 2)
            val peer = open()
            val notes = notes()
            engine.switchPreset("没有这个🙃", default = false)
            val r4 = peer.expect("_litemiyu/session/preset")
            peer.error(r4.get("id"), -32602, "没有预设「没有这个🙃」", json("""{"field":"preset","reason":"unknown_preset"}"""))
            await("said", read = { notes.toList() }) { it.contains(PresetNote.Said("没有预设「没有这个🙃」")) }
            engine.switchPreset("bare", default = true)
            val r = peer.expect("_litemiyu/session/preset")
            peer.notification("_litemiyu/session/preset", json("""{"preset":$bare,"said":"预设已换成「无功能」","sessionId":"${EngineHarness.SID}"}"""))
            peer.result(r.get("id"), json("""{"changed":true,"default":true,"preset":$bare,"said":"预设已换成「无功能」","defaultError":"没存成：磁盘满了💾"}"""))
            await("default error", read = { notes.toList() }) { it.contains(PresetNote.Said("没存成：磁盘满了💾")) }
            awaitOpen("switched anyway") { it.preset?.id == "bare" }
        }
    }

    @Test
    fun newWithAPresetAsksTheCoreFirstAndStaysOnRefusal() = harness { h ->
        run {
            extraCaps = mapOf("presets" to 1)
            val peer = open()
            spoke(peer)
            val refused = Collections.synchronizedList(mutableListOf<String>())
            engine.newSessionWith("没有这个🙃") { refused += it }
            val bad = peer.expect("session/new")
            assertEquals("没有这个🙃", bad.getJSONObject("params").getJSONObject("_meta").getJSONObject("litemiyu").getString("preset"))
            peer.error(bad.get("id"), -32602, "没有预设「没有这个🙃」", json("""{"field":"preset","reason":"unknown_preset"}"""))
            await("refused", read = { refused.toList() }) { it == listOf("没有预设「没有这个🙃」") }
            assertEquals(EngineHarness.SID, engine.open.value.sessionId)
            peer.expectNothing()
            engine.newSessionWith("bare") { refused += it }
            val ok = peer.expect("session/new")
            peer.result(ok.get("id"), JSONObject().put("sessionId", "s-bare").put("configOptions", EngineHarness.OPTIONS)
                .put("_meta", json("""{"litemiyu":{"preset":$bare}}""")))
            val s = awaitOpen("new bare") { it.sessionId == "s-bare" && it.status == SessionStatus.Open }
            assertEquals("bare", s.preset?.id)
        }
    }

    @Test
    fun anOldCoreGetsNoneOfIt() = harness { h ->
        run {
            val peer = open()
            val ready = engine.core.value as CoreStatus.Ready
            assertEquals(0, ready.presets)
            assertFalse(ready.mcp)
            assertFalse(ready.ignored)
            assertEquals(0, engine.presets.version)
            engine.switchPreset("bare", default = true)
            peer.expectNothing()
            assertNull(engine.presets.work.value)
            // 只能列（1）的核心也不在会话里换
            extraCaps = mapOf("presets" to 1)
        }
    }

    @Test
    fun aNewCoreDeclaresAllThree() = harness { h ->
        run {
            extraCaps = mapOf("presets" to 2, "mcp" to 1, "ignored" to 1)
            open()
            val ready = engine.core.value as CoreStatus.Ready
            assertEquals(2, ready.presets)
            assertTrue(ready.mcp)
            assertTrue(ready.ignored)
            assertEquals(2, engine.presets.version)
        }
    }
}
