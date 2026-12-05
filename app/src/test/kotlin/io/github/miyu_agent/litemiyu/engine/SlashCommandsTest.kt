package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.AvailableCommand
import io.github.miyu_agent.litemiyu.acp.SettingChoice
import io.github.miyu_agent.litemiyu.acp.SettingItem
import io.github.miyu_agent.litemiyu.acp.SettingKind
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 命令列表合表、回车时认命令（终端 `lm2-ui/src/commands.rs` 的 `read`、`typed`）、`/stop`、`/new` 怎么办（h96）。 */
class SlashCommandsTest {
    // 核心 49f8d6d 报的次序：compact、clear、loop（能开循环的会话才有）
    private val compact = AvailableCommand("compact", "立即压缩上下文，后面可以写摘要的要求 🗜️", "给摘要的要求")
    private val clear = AvailableCommand("clear", "清空上下文", null)
    private val loop = AvailableCommand("loop", "循环执行", "[[<间隔>] <要说的话> | off]")
    private val texts: (AppRun) -> Pair<String, String?> = {
        when (it) {
            AppRun.STOP -> "停止这个会话中所有正在运行的任务" to null
            AppRun.NEW -> "开一个新会话" to null
        }
    }
    private val all = SlashCommands.merge(listOf(compact, clear, loop), texts)

    @Test
    fun theListFollowsTheTerminalOrderWithTheAppsOwnMixedIn() {
        assertEquals(listOf("stop", "clear", "compact", "new", "loop"), all.map { it.name })
        assertEquals(AppRun.STOP, all[0].app)
        assertNull("核心的交给核心", all[1].app)
        assertEquals("核心给的字照用", compact.description, all[2].description)
        // 「无功能」的会话核心不报 loop：不列
        assertEquals(listOf("stop", "clear", "compact", "new"), SlashCommands.merge(listOf(compact, clear), texts).map { it.name })
    }

    @Test
    fun whenTheCoreReportsOneOfOursTheCoresWinsAndThereIsOnlyOne() {
        val coreStop = AvailableCommand("stop", "Stop it all ⏹", null)
        val extra = AvailableCommand("zzz-新命令", "核心以后加的", null)
        val merged = SlashCommands.merge(listOf(compact, coreStop, extra), texts)
        assertEquals(listOf("stop", "compact", "new", "zzz-新命令"), merged.map { it.name })
        assertNull("核心报了：交给核心办", merged[0].app)
        assertEquals("Stop it all ⏹", merged[0].description)
    }

    @Test
    fun linesAreReadLikeTheTerminal() {
        assertEquals(SlashLine.Command(all[0], null), SlashCommands.read("/stop", all))
        assertEquals(SlashLine.Command(all[0], null), SlashCommands.read("  /stop  ", all))
        assertEquals("不带字的命令后面跟了字：一句话", SlashLine.Talk, SlashCommands.read("/stop 了吗？🙂", all))
        assertEquals("换行后面的也算字", SlashLine.Talk, SlashCommands.read("/stop\n第二行", all))
        val newWith = SlashCommands.read("/new full", all) as SlashLine.Command
        assertEquals(AppRun.NEW, newWith.command.app)
        assertEquals("full", newWith.words)
        assertEquals("带字的核心命令", SlashLine.Command(all[2], "只留结论 📌"), SlashCommands.read("/compact 只留结论 📌", all))
        assertEquals(SlashLine.Unknown, SlashCommands.read("/nosuch", all))
        assertEquals("刚打一个 /", SlashLine.Unknown, SlashCommands.read("/", all))
        assertEquals("没有的命令后面跟了字：一句话", SlashLine.Talk, SlashCommands.read("/etc 目录是干什么的", all))
        assertEquals(SlashLine.Talk, SlashCommands.read("/你吃了吗", all))
        assertEquals("路径", SlashLine.Talk, SlashCommands.read("/home/me/a.txt", all))
        assertEquals("名字要紧挨着 /", SlashLine.Talk, SlashCommands.read("/ stop", all))
        assertEquals(SlashLine.Talk, SlashCommands.read("你好 /stop", all))
        assertEquals("大小写不同不是这条（同终端）", SlashLine.Unknown, SlashCommands.read("/STOP", all))
    }

    @Test
    fun namesAreTypedLikeTheTerminal() {
        assertEquals("", SlashCommands.typed("/"))
        assertEquals("foo-bar_2", SlashCommands.typed("/foo-bar_2 带字"))
        assertEquals("github:review-pr", SlashCommands.typed("/github:review-pr 123"))
        assertNull(SlashCommands.typed("/a:b:c"))
        assertNull(SlashCommands.typed("/1st"))
        assertNull(SlashCommands.typed("/中文"))
        assertNull(SlashCommands.typed("stop"))
    }

    @Test
    fun theMenuListsTheAppsOwnToo() {
        assertEquals(listOf("stop", "clear", "compact", "new", "loop"), CommandMenu.match("/", all)?.map { it.name })
        assertEquals(listOf("new"), CommandMenu.match("/n", all)?.map { it.name })
        assertNull("打全了：可以直接发", CommandMenu.match("/stop", all))
        assertEquals("不带参数的提示：填进去就能发", "/new", CommandMenu.fill(all[3]))
        assertEquals("/stop", CommandMenu.fill(all[0]))
        val reset = MenuCommand("clear", "清空上下文", null, aliases = listOf("reset"))
        assertEquals("别名也筛（终端 filter）", listOf("clear"), CommandMenu.match("/res", listOf(reset))?.map { it.name })
    }

    @Test
    fun stopSaysNothingIsRunningOnlyOnAFreshIdleSession() {
        assertTrue(SlashCommands.nothingToStop(running = false, looping = false, jobsRunning = 0, untouched = true))
        assertFalse(SlashCommands.nothingToStop(running = true, looping = false, jobsRunning = 0, untouched = true))
        assertFalse(SlashCommands.nothingToStop(running = false, looping = true, jobsRunning = 0, untouched = true))
        assertFalse(SlashCommands.nothingToStop(running = false, looping = false, jobsRunning = 2, untouched = true))
        assertFalse("说过话的照终端不印字、照样交核心", SlashCommands.nothingToStop(running = false, looping = false, jobsRunning = 0, untouched = false))
    }

    private fun presets(default: String) = SettingItem(
        "sessions.default", null, null, "默认预设", null, SettingKind("choice"), null, null, null,
        listOf(SettingChoice("full", "全部功能"), SettingChoice("bare", "无功能"), SettingChoice("写作🖊", "写作🖊")),
        default, "full", default == "full", JSONObject(),
    )

    @Test
    fun newWithAPresetNameLikeTheTerminal() {
        assertEquals(NewWith.Open, SlashCommands.newWith(null, null))
        assertEquals(NewWith.Open, SlashCommands.newWith("full", presets("full")))
        assertEquals("名字也认", NewWith.Open, SlashCommands.newWith("全部功能", presets("full")))
        assertEquals(NewWith.Open, SlashCommands.newWith("写作🖊", presets("写作🖊")))
        assertEquals(NewWith.OnlyDefault, SlashCommands.newWith("bare", presets("full")))
        assertEquals(NewWith.Unknown("没有这个"), SlashCommands.newWith("没有这个", presets("full")))
        assertEquals("预设的设置项没取到：不乱开", NewWith.OnlyDefault, SlashCommands.newWith("bare", null))
    }
}
