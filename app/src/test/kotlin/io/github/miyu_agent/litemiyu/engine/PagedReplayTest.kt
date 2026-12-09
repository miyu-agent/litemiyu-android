package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.SessionUpdate
import io.github.miyu_agent.litemiyu.acp.turnTag
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 分段载入（EnginePages.kt）拼出来的行和整份载入的一样。数据是帮手一百三十八在模拟器上对着真核心（db049de 同一份 Android 代码）录的收发
 * （`resources/pages/r3.json`：一个 10 轮的会话：说话带表情、带图、只有图、想一想、前台命令、后台命令叫醒一轮、`/compact`、再说两句）：
 * 整份载入的 33 条；分段载入最近 2 轮再往前每 2 轮取到头；从头每 1 轮往后取到尾。
 */
class PagedReplayTest {
    private val clock = { 1_796_831_000_000L }
    private val data = JSONObject(javaClass.getResourceAsStream("/pages/r3.json")!!.bufferedReader(Charsets.UTF_8).readText())

    private fun updates(a: JSONArray): List<SessionUpdate> = (0 until a.length()).map { SessionUpdate.parse(a.getJSONObject(it)) }
    private fun pageUpdates(key: String): List<List<SessionUpdate>> = data.getJSONArray(key).let { a -> (0 until a.length()).map { updates(a.getJSONObject(it).getJSONArray("updates")) } }

    /** 整份载入（同 Engine：旧核心、没有分段）。 */
    private fun whole(): Transcript {
        val t = Transcript(clock)
        for (u in updates(data.getJSONArray("whole"))) Updates.apply(u, t, true, {}, clock)
        return t
    }

    /** 分段载入最近的那一段（同 Engine.handle：重放时照轮号定 key），再把 [older]（旧的在前）一段段接在前面（新的先接）。 */
    private fun paged(main: List<SessionUpdate>, older: List<List<SessionUpdate>>): Transcript {
        val t = Transcript(clock)
        t.coreKeys = true
        for (u in main) {
            u.turnTag()?.let { t.tag = it }
            Updates.apply(u, t, true, {}, clock)
        }
        t.tag = null
        for (p in older.asReversed()) t.prepend(replayPage(p, true, clock))
        return t
    }

    /** 去掉 key、思考那一步的编号（照本地的轮数起的）以后的样子。 */
    private fun shape(items: List<ChatItem>): List<String> = items.map {
        it.toString().replace(Regex("key=[^,)]*"), "key=").replace(Regex("id=[utfwnc]-?\\d[^,)]*"), "id=")
    }

    private fun export(items: List<ChatItem>): String =
        Export.markdown("标题🙂", "s1", items, Export.Options(thinking = true, fullTools = true), Export.Words("你", "回答", "思考", "失败", "没执行", "回报"))

    private fun assertSame(expected: List<ChatItem>, actual: List<ChatItem>) {
        assertEquals(shape(expected).joinToString("\n"), shape(actual).joinToString("\n"))
        assertEquals(export(expected), export(actual))
        assertEquals("key 不重", actual.size, actual.map { it.key }.toSet().size)
    }

    @Test
    fun latestTurnsThenEarlierPagesToTheStartAreTheWholeReplay() {
        val w = whole().snapshot()
        assertTrue(w.size > 15)
        val before = pageUpdates("before")
        val p = paged(updates(data.getJSONArray("load")), before.asReversed())
        assertSame(w, p.snapshot())
    }

    @Test
    fun oneTurnPagesFromTheStartAreTheWholeReplay() {
        val w = whole().snapshot()
        val fwd = pageUpdates("forward").filter { it.isNotEmpty() }
        // 最后一段当打开时那一段，前面的一段段接上
        val p = paged(fwd.last(), fwd.dropLast(1))
        assertSame(w, p.snapshot())
    }

    @Test
    fun aPageInFrontKeepsTheKeysOfAOnePieceReload() {
        // 游标失效以后原地重新载入成一份（手里的轮数加一段）：你说的话、回答、收尾行的 key 和原来接起来的一样，列表照 key 留着位置
        val fwd = pageUpdates("forward").filter { it.isNotEmpty() }
        val pieces = paged(fwd.last(), fwd.dropLast(1)).snapshot()
        val one = paged(fwd.flatten(), emptyList()).snapshot()
        val keep = { l: List<ChatItem> -> l.filter { it is ChatItem.User || it is ChatItem.Answer || it is ChatItem.Footer || it is ChatItem.Woke }.map { it.key } }
        assertEquals(keep(one), keep(pieces))
    }

    @Test
    fun undoingATurnInAnEarlierPageCutsThereLikeTheWholeOne() {
        val w = whole()
        val before = pageUpdates("before")
        val p = paged(updates(data.getJSONArray("load")), before.asReversed())
        // 撤回第 11 轮（「想一想」）：它在前面接上的段里
        val wk = UndoCut.from(w.snapshot(), 11)!!
        val pk = UndoCut.from(p.snapshot(), 11)!!
        val wGone = w.dropFrom(wk)
        val pGone = p.dropFrom(pk)
        assertEquals(shape(wGone), shape(pGone))
        assertEquals(shape(w.snapshot()), shape(p.snapshot()))
        assertTrue(p.items.isEmpty())
        // 撤完再说一句：接在后面，key 不和前面的撞
        p.userMessage("再来一句🎯", live = true)
        w.userMessage("再来一句🎯", live = true)
        assertEquals(shape(w.snapshot()), shape(p.snapshot()))
        assertEquals(p.snapshot().size, p.snapshot().map { it.key }.toSet().size)
        assertTrue(!p.isEmpty)
    }

    @Test
    fun aSessionWithOnlyEarlierRowsIsNotEmpty() {
        val t = Transcript(clock)
        t.prepend(listOf(ChatItem.User("u2", "第一句🙂", 0)))
        assertTrue("前面接上的行也算（不然离开时会被当成空会话删掉）", !t.isEmpty)
        t.clear()
        assertTrue(t.isEmpty)
    }

    @Test
    fun aPageCountsItsTurns() {
        val load = updates(data.getJSONArray("load"))
        assertEquals(2, load.turns())
        assertEquals(0, emptyList<SessionUpdate>().turns())
    }
}
