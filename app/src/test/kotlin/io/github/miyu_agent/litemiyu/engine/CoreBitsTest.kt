package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.SessionUpdate
import io.github.miyu_agent.litemiyu.acp.json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 核心 494ffaa 补的几样（docs/01 第二十一～二十三节）：重放里出错的那一轮、核心给人看的提示、技能的列表和开关。
 * 形状照帮手七十二在模拟器上对着真核心存下的（`h72/walk/gaps-1/transcript-b.txt`、`fin-skills2/transcript-a.txt`）。
 */
class CoreBitsTest {
    private val sid = EngineHarness.SID

    @Test
    fun aReplayedFailedTurnIsDrawnLikeTheLiveOne() {
        val t = Transcript { 0L }
        fun put(u: String) = Updates.apply(SessionUpdate.parse(json(u)), t, true) { 0L }
        put("""{"_meta":{"litemiyu":{"turn":5}},"content":{"text":"SCENE-429 慢一点😵","type":"text"},"sessionUpdate":"user_message_chunk"}""")
        put("""{"_meta":{"litemiyu":{"session":{"cacheBreaks":0,"cacheRead":0,"cacheWrite":0,"compactions":0,"context":{"compactionLine":79,"state":null,"used":0,"window":128000},"input":0,"output":0,"parts":[],"total":0},
            "turn":{"cacheRead":0,"cacheWrite":0,"error":{"data":{"class":"rate_limited"},"message":"HTTP 429: 慢一点😵 rate limited"},"input":0,"model":"fake/m1","output":0,"parts":[],"seconds":8.063,"startedAt":"2026-12-04T23:46:32+08:00"}}},
            "sessionUpdate":"usage_update","size":128000,"used":0}""")
        val f = t.snapshot().last() as ChatItem.Footer
        assertEquals(TurnOutcome.Failed("HTTP 429: 慢一点😵 rate limited", "rate_limited"), f.outcome)
        // 好好结束的照旧
        put("""{"_meta":{"litemiyu":{"turn":6}},"content":{"text":"再说一句🙂","type":"text"},"sessionUpdate":"user_message_chunk"}""")
        put("""{"content":{"text":"好的","type":"text"},"sessionUpdate":"agent_message_chunk"}""")
        put("""{"_meta":{"litemiyu":{"turn":{"cacheRead":0,"cacheWrite":0,"input":1200,"model":"fake/m1","output":20,"parts":["23:47","fake/m1","0.1s","1.2k(C0%)"],"seconds":0.1}}},"sessionUpdate":"usage_update","size":128000,"used":1220}""")
        assertEquals(TurnOutcome.Done, (t.snapshot().last() as ChatItem.Footer).outcome)
    }

    @Test
    fun coreNoticesShowOnceUntilDismissed() = harness { _ ->
        val peer = open()
        val text = "MCP 服务 浏览器🌐 的工具超过上限，超出的部分没有提供给 AI（/data/data/io.github.miyu_agent.litemiyu/files/config/config.toml）"
        val p = json("""{"sessionId":"$sid","key":"core/mcp/tools-cut","text":"$text"}""")
        peer.notification("_litemiyu/session/notice", p)
        peer.notification("_litemiyu/session/notice", p)
        val s = awaitOpen("notice") { it.notices.isNotEmpty() }
        assertEquals(text, s.notices.single().text)
        engine.dismissNotice(sid, "core/mcp/tools-cut", text)
        awaitOpen("dismissed") { it.notices.isEmpty() }
        // 点掉的同一句不再出；字变了的（又超了一次、数不一样）照出
        peer.notification("_litemiyu/session/notice", p)
        peer.notification("_litemiyu/session/notice", json("""{"sessionId":"$sid","key":"core/mcp/tools-cut","text":"$text 2"}"""))
        val again = awaitOpen("changed") { it.notices.isNotEmpty() }
        assertEquals(listOf("$text 2"), again.notices.map { it.text })
        // 两个服务都超了：同一个 key、两句，各留一张（帮手七十六：原来认 key 换掉，前一个服务的那句丢了）
        val other = "MCP 服务 文件📁 的工具超过上限，超出的部分没有提供给 AI"
        peer.notification("_litemiyu/session/notice", json("""{"sessionId":"$sid","key":"core/mcp/tools-cut","text":"$other"}"""))
        val two = awaitOpen("two") { it.notices.size == 2 }
        assertEquals(listOf("$text 2", other), two.notices.map { it.text })
    }

    @Test
    fun skillsListAndSetFollowTheCore() = harness { _ ->
        extraCaps = mapOf("skills" to 1)
        val peer = open()
        val hub = SkillsHub(engine.scope) { engine.client }
        hub.load()
        peer.result(peer.expect("_litemiyu/skills/list").get("id"), json("""{"broken":["读不了 /data/data/io.github.miyu_agent.litemiyu/files/config/skills/坏的🙈/SKILL.md"],"skills":[
            {"name":"skill-creator","on":true,"shown":"写技能","source":"builtin","summary":"在技能文件夹里写一个技能"},
            {"name":"web","on":true,"shown":"web","source":"bundled","summary":"Browse the web."},
            {"name":"commit-message","on":true,"shown":"提交说明📝","source":"user","summary":"给暂存的改动写提交说明"}]}"""))
        val got = await("list", read = { hub.state.value }) { it.list != null }.list!!
        assertEquals(listOf("skill-creator", "web", "commit-message"), got.skills.map { it.name })
        assertEquals(listOf(true, true, false), got.skills.map { it.builtIn })
        assertEquals(1, got.broken.size)
        hub.set("web", false)
        val set = peer.expect("_litemiyu/skills/set")
        assertEquals("web", set.getJSONObject("params").getString("name"))
        assertEquals(false, set.getJSONObject("params").getBoolean("on"))
        peer.result(set.get("id"), json("""{"skill":{"name":"web","on":false,"shown":"web","source":"bundled","summary":"Browse the web."}}"""))
        val after = await("set", read = { hub.state.value }) { it.busy == null && it.list?.skills?.first { s -> s.name == "web" }?.on == false }
        assertNull(after.error)
        // 核心回错（没有这个技能：人在外面把它删了）：写核心的原话，列表照核心再取一次（帮手七十六在模拟器上看到删掉的那一行还留着）
        hub.set("commit-message", true)
        val bad = peer.expect("_litemiyu/skills/set")
        peer.error(bad.get("id"), -32602, "没有这个技能", json("""{"field":"name","reason":"unknown_skill"}"""))
        peer.result(peer.expect("_litemiyu/skills/list").get("id"), json("""{"broken":[],"skills":[
            {"name":"skill-creator","on":true,"shown":"写技能","source":"builtin","summary":"在技能文件夹里写一个技能"},
            {"name":"web","on":false,"shown":"web","source":"bundled","summary":"Browse the web."}]}"""))
        val err = await("error", read = { hub.state.value }) { it.error != null && it.busy == null }
        assertEquals("没有这个技能", err.error)
        assertEquals(listOf("skill-creator", "web"), err.list!!.skills.map { it.name })
        assertTrue(err.list.broken.isEmpty())
    }

    @Test
    fun skillsThatCannotBeReadCanBeRetried() = harness { _ ->
        extraCaps = mapOf("skills" to 1)
        val peer = open()
        val hub = SkillsHub(engine.scope) { engine.client }
        hub.load()
        peer.error(peer.expect("_litemiyu/skills/list").get("id"), -32602, "配置文件读不懂：第 3 行😵", json("""{"reason":"config_broken"}"""))
        val failed = await("failed", read = { hub.state.value }) { it.error != null && !it.loading }
        assertNull(failed.list)
        assertEquals("配置文件读不懂：第 3 行😵", failed.error)
        // 重试：上一次的话收掉，取到了照画
        hub.load()
        val again = peer.expect("_litemiyu/skills/list")
        assertNull(await("retrying", read = { hub.state.value }) { it.loading }.error)
        peer.result(again.get("id"), json("""{"broken":[],"skills":[{"name":"web","on":true,"shown":"网页🌐","source":"bundled","summary":"搜索网页、读网页"}]}"""))
        val ok = await("loaded", read = { hub.state.value }) { it.list != null && !it.loading }
        assertNull(ok.error)
        assertEquals(listOf("网页🌐"), ok.list!!.skills.map { it.shown })
    }
}
