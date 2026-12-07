package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.FakePeer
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
 * 编辑预设（docs/01 第二十九节）：一个预设那一页（看、开关、已经没有的去掉、全开全关、改名、删除）、新建、设置列表里默认预设那一项换成回答里的。假对端说的话照
 * 核心 05aa234 的约定（`h125/contract-changes.md` 第一节，帮手一百二十五实测）。
 */
class PresetEditingTest {
    private val mine = """{"id":"只读📖","name":"只读📖","builtin":false,"default":true}"""

    private fun tree(preset: String = mine, read: Boolean = true, missing: Boolean = true, extra: String = "") = json(
        """{"preset":$preset,
           "groups":[{"group":0,"title":"内置工具","on":${if (read) 1 else 0},"total":2,"empty":null},{"group":2,"title":"技能","on":0,"total":0,"empty":"还没有技能"}
             ${if (missing) """,{"group":5,"title":null,"on":1,"total":1,"empty":null}""" else ""}],
           "features":[{"id":"read","name":"read","label":"读取","group":0,"on":$read,"globalOff":false,"missing":false,"note":null,"warn":false},
             {"id":"shell","name":"shell","label":"执行命令","group":0,"on":false,"globalOff":false,"missing":false,"note":null,"warn":false}
             ${if (missing) """,{"id":"skill-旧的🗂","name":"旧的🗂","label":"旧的🗂","group":5,"on":true,"globalOff":false,"missing":true,"note":"已不存在，Enter 移除","warn":true}""" else ""}],
           "words":{"nameRow":"名称","toggleAll":"全开/全关"}$extra}""",
    )

    private val setting = """{"key":"sessions.default","label":"默认预设","kind":"choice","value":"写代码🖥","isDefault":false,
        "choices":[{"value":"full","label":"全部功能"},{"value":"bare","label":"无功能"},{"value":"写代码🖥","label":"写代码🖥"}]}"""

    /** 上一个收到的请求的编号（回它用）。 */
    private var last: Any? = null

    private fun EngineHarness.req(peer: FakePeer, method: String): JSONObject = peer.expect(method).also { last = it.get("id") }

    private fun FakePeer.lastId(): Any = checkNotNull(last)

    private fun EngineHarness.page(id: String = "只读📖", wrote: MutableList<Any?> = mutableListOf()) =
        PresetPageHub(engine.scope, { engine.client }, id) { s -> wrote += s; engine.settings.presetsWritten(s) }

    private fun refused(peer: FakePeer, req: JSONObject, message: String, field: String, reason: String) =
        peer.error(req.get("id"), -32602, message, JSONObject().put("field", field).put("reason", reason))

    private fun <T> EngineHarness.collect(flow: kotlinx.coroutines.flow.Flow<T>): MutableList<T> {
        val got = Collections.synchronizedList(mutableListOf<T>())
        @Suppress("OPT_IN_USAGE")
        GlobalScope.launch(start = CoroutineStart.UNDISPATCHED) { flow.collect { got += it } }
        return got
    }

    @Test
    fun seeTheGroupsToggleOneAndRemoveAGoneOne() = harness { h ->
        run {
            extraCaps = mapOf("presets" to 3)
            val peer = open()
            val wrote = mutableListOf<Any?>()
            val p = page(wrote = wrote)
            p.load()
            val t = req(peer, "_litemiyu/presets/tree")
            assertEquals("只读📖", t.getJSONObject("params").getString("preset"))
            peer.result(t.get("id"), tree())
            val s = await("tree", read = { p.state.value }) { it.tree != null }
            assertEquals(listOf("read", "shell", "skill-旧的🗂"), s.tree!!.features.map { it.id })
            // 开着的一项点了：发 on 取反
            p.toggle(s.tree.features[0])
            val set = req(peer, "_litemiyu/presets/set").getJSONObject("params")
            assertEquals("read", set.getString("feature"))
            assertFalse(set.getBoolean("on"))
            assertEquals("read", p.state.value.busy)
            peer.result(peer.lastId(), tree(read = false, extra = ""","changed":true,"said":"已保存""""))
            val off = await("off", read = { p.state.value }) { it.busy == null && it.tree?.features?.first()?.on == false }
            assertEquals(0, off.tree!!.groups[0].on)
            assertEquals(listOf<Any?>(null), wrote)
            // 已经没有的那一项：发 on: false，回来那一组就没了
            p.toggle(off.tree.features.last())
            val gone = req(peer, "_litemiyu/presets/set").getJSONObject("params")
            assertEquals("skill-旧的🗂", gone.getString("feature"))
            assertFalse(gone.getBoolean("on"))
            peer.result(peer.lastId(), tree(read = false, missing = false, extra = ""","changed":true,"said":"已保存""""))
            val after = await("removed", read = { p.state.value }) { it.tree?.groups?.size == 2 }
            assertTrue(after.tree!!.features.none { it.missing })
            // 没写（本来就是这样的）不算写过
            p.toggleAll()
            req(peer, "_litemiyu/presets/all")
            peer.result(peer.lastId(), tree(read = false, missing = false, extra = ""","changed":false,"said":null"""))
            await("all", read = { p.state.value }) { it.busy == null }
            assertEquals(2, wrote.size)
            assertTrue(engine.settings.consumeChanged())
        }
    }

    @Test
    fun builtInsAreOnlyLookedAt() = harness { h ->
        run {
            extraCaps = mapOf("presets" to 3)
            val peer = open()
            val p = page("full")
            p.load()
            req(peer, "_litemiyu/presets/tree")
            peer.result(peer.lastId(), tree("""{"id":"full","name":"全部功能","builtin":true,"default":false}""", missing = false))
            val s = await("tree", read = { p.state.value }) { it.tree != null }
            // 自带的：开关、全开全关、改名、删除一样都不发
            p.toggle(s.tree!!.features[1])
            p.toggleAll()
            p.askRename()
            p.askDelete()
            peer.expectNothing()
        }
    }

    @Test
    fun renameAsksFirstKeepsTheWindowOnABadNameThenFollowsTheNewName() = harness { h ->
        run {
            extraCaps = mapOf("presets" to 3)
            val peer = open()
            val p = page("写代码💻")
            p.load()
            req(peer, "_litemiyu/presets/tree")
            peer.result(peer.lastId(), tree("""{"id":"写代码💻","name":"写代码💻","builtin":false,"default":true}"""))
            await("tree", read = { p.state.value }) { it.tree != null }
            p.askRename()
            val ask = req(peer, "_litemiyu/presets/rename").getJSONObject("params")
            assertTrue(ask.isNull("name"))
            peer.result(peer.lastId(), json("""{"renamed":false,"ask":{"title":"名称","value":"写代码💻"}}"""))
            val form = await("form", read = { p.state.value.rename }) { it != null }!!
            assertEquals(NameForm("名称", "写代码💻"), form)
            // 名字不合格：话写在窗里，窗不关
            p.rename("写 代码")
            val bad = req(peer, "_litemiyu/presets/rename")
            assertEquals("写 代码", bad.getJSONObject("params").getString("name"))
            refused(peer, bad, "最多 32 个字符，不能有空格、句点，不能以 - 开头", "name", "name_bad")
            val kept = await("kept", read = { p.state.value.rename }) { it?.error != null }!!
            assertEquals("最多 32 个字符，不能有空格、句点，不能以 - 开头", kept.error)
            assertFalse(kept.busy)
            // 改成了：换成新的编号、重取整页，默认预设那一项换上核心回的
            p.rename("写代码🖥")
            req(peer, "_litemiyu/presets/rename")
            peer.result(peer.lastId(), json("""{"renamed":true,"preset":{"id":"写代码🖥","name":"写代码🖥","builtin":false,"default":true},"said":"已保存","setting":$setting}"""))
            val again = req(peer, "_litemiyu/presets/tree")
            assertEquals("写代码🖥", again.getJSONObject("params").getString("preset"))
            val s = p.state.value
            assertNull(s.rename)
            assertEquals("写代码🖥", s.id)
            assertTrue(engine.settings.consumeChanged())
        }
    }

    @Test
    fun deleteAsksCancelSendsNothingYesDeletes() = harness { h ->
        run {
            extraCaps = mapOf("presets" to 3)
            val peer = open()
            val p = page()
            val said = collect(p.said)
            p.load()
            req(peer, "_litemiyu/presets/tree")
            peer.result(peer.lastId(), tree())
            await("tree", read = { p.state.value }) { it.tree != null }
            p.askDelete()
            val ask = req(peer, "_litemiyu/presets/delete").getJSONObject("params")
            assertEquals("ask", ask.getString("how"))
            peer.result(peer.lastId(), json("""{"deleted":false,"ask":{"title":"删除「只读📖」？","text":"已开始的会话不受影响","choices":["删除","取消"]}}"""))
            val a = await("ask", read = { p.state.value.delete }) { it != null }!!
            assertEquals(listOf("删除", "取消"), a.choices)
            // 取消：什么都不发
            p.answerDelete(false)
            peer.expectNothing()
            assertNull(p.state.value.delete)
            p.askDelete()
            req(peer, "_litemiyu/presets/delete")
            peer.result(peer.lastId(), json("""{"deleted":false,"ask":{"title":"删除「只读📖」？","text":"已开始的会话不受影响","choices":["删除","取消"]}}"""))
            await("ask", read = { p.state.value.delete }) { it != null }
            p.answerDelete(true)
            val now = req(peer, "_litemiyu/presets/delete").getJSONObject("params")
            assertEquals("now", now.getString("how"))
            peer.result(peer.lastId(), json("""{"deleted":true,"said":"已删除「只读📖」","setting":$setting}"""))
            await("deleted", read = { p.state.value }) { it.deleted }
            await("said", read = { said.toList() }) { it == listOf("已删除「只读📖」") }.let { }
        }
    }

    @Test
    fun aPresetDeletedElsewhereLeavesNothingToTap() = harness { h ->
        run {
            extraCaps = mapOf("presets" to 3)
            val peer = open()
            val p = page()
            p.load()
            req(peer, "_litemiyu/presets/tree")
            peer.result(peer.lastId(), tree())
            val s = await("tree", read = { p.state.value }) { it.tree != null }
            p.toggle(s.tree!!.features[0])
            refused(peer, req(peer, "_litemiyu/presets/set"), "没有预设「只读📖」", "preset", "unknown_preset")
            val g = await("gone", read = { p.state.value }) { it.gone }
            assertNull(g.tree)
            assertEquals("没有预设「只读📖」", g.problem?.message)
            // 别的错（写不进）：话写在上面，页面留着
            val q = page("别的")
            q.load()
            req(peer, "_litemiyu/presets/tree")
            peer.result(peer.lastId(), tree())
            val qs = await("tree", read = { q.state.value }) { it.tree != null }
            q.toggleAll()
            peer.error(req(peer, "_litemiyu/presets/all").get("id"), -32603, "没存成：磁盘已满", JSONObject().put("reason", "internal"))
            val failed = await("failed", read = { q.state.value }) { it.problem != null }
            assertFalse(failed.gone)
            assertEquals(qs.tree, failed.tree)
            assertEquals("没存成：磁盘已满", failed.problem?.message)
        }
    }

    @Test
    fun createAsksForTheTitleFollowsTheBaseAndOpensTheNewOne() = harness { h ->
        run {
            extraCaps = mapOf("presets" to 3)
            val peer = open()
            val c = PresetCreateHub(engine.scope, { engine.client }, engine.settings::presetsWritten)
            val made = collect(c.created)
            c.open()
            val first = req(peer, "_litemiyu/presets/create").getJSONObject("params")
            assertTrue(first.isNull("name"))
            assertTrue(first.isNull("base"))
            peer.result(peer.lastId(), json("""{"created":false,"ask":{"title":"新建预设：名称"}}"""))
            assertEquals("新建预设：名称", await("form", read = { c.form.value }) { it != null }!!.title)
            // 换成以「无功能」为底：再问一次标题
            c.open("bare")
            assertEquals("bare", req(peer, "_litemiyu/presets/create").getJSONObject("params").getString("base"))
            peer.result(peer.lastId(), json("""{"created":false,"ask":{"title":"基于「无功能」新建：名称"}}"""))
            val f = await("bare", read = { c.form.value }) { it?.base == "bare" }!!
            assertEquals("基于「无功能」新建：名称", f.title)
            c.submit("bare")
            val r = req(peer, "_litemiyu/presets/create").getJSONObject("params")
            assertEquals("bare", r.getString("name"))
            assertEquals("bare", r.getString("base"))
            refused(peer, JSONObject().put("id", peer.lastId()), "full 和 bare 是自带预设的名称", "name", "name_built_in")
            assertEquals("full 和 bare 是自带预设的名称", await("err", read = { c.form.value }) { it?.error != null }!!.error)
            c.submit("只读📖")
            req(peer, "_litemiyu/presets/create")
            peer.result(peer.lastId(), json("""{"created":true,"preset":{"id":"只读📖","name":"只读📖","builtin":false,"default":false},"said":"已新建「只读📖」","setting":$setting}"""))
            await("made", read = { made.toList() }) { it == listOf("只读📖" to "已新建「只读📖」") }
            assertNull(c.form.value)
            assertTrue(engine.settings.consumeChanged())
        }
    }

    @Test
    fun theSettingInTheAnswerReplacesTheDefaultPresetItem() = harness { h ->
        run {
            extraCaps = mapOf("presets" to 3)
            val peer = open()
            engine.settings.loadItems()
            peer.result(req(peer, "_litemiyu/settings/list").get("id"), json(
                """{"items":[{"key":"sessions.default","label":"默认预设","kind":"choice","value":"写代码💻","isDefault":false,
                   "choices":[{"value":"full","label":"全部功能"},{"value":"bare","label":"无功能"},{"value":"写代码💻","label":"写代码💻"}]},
                   {"key":"ui.language","label":"界面语言","kind":"choice","value":null,"isDefault":true,"choices":[]}]}""",
            ))
            awaitSettings("items") { it.items != null }
            engine.settings.presetsWritten(io.github.miyu_agent.litemiyu.acp.SettingItem.parse(json(setting)))
            val s = awaitSettings("replaced") { st -> st.items?.first()?.value == "写代码🖥" }
            assertEquals(listOf("sessions.default", "ui.language"), s.items!!.map { it.key })
            assertEquals(listOf("full", "bare", "写代码🖥"), s.items.first().choices.map { it.value })
        }
    }
}
