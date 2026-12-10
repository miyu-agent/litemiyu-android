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
            AppRun.MODEL -> "更换模型，同时设为默认" to "[<模型名>]"
            AppRun.EFFORT -> "更改思考程度" to "[<档位>]"
            else -> it.name.lowercase() + " 的说明🙂" to null
        }
    }
    private val order = listOf(
        "undo", "restore", "redo", "edit", "stop", "clear", "compact", "rename", "new", "preset", "delete", "sessions", "jump", "files", "model", "effort",
        "config", "status", "copy", "export", "loop",
    )
    private fun cmd(name: String) = all.first { it.name == name }
    private val all = SlashCommands.merge(listOf(compact, clear, loop), texts = texts)

    @Test
    fun theListFollowsTheTerminalOrderWithTheAppsOwnMixedIn() {
        assertEquals("终端清单的次序", order, all.map { it.name })
        assertEquals(AppRun.UNDO, all[0].app)
        assertEquals(AppRun.STOP, cmd("stop").app)
        assertNull("核心的交给核心", cmd("clear").app)
        assertEquals("核心给的字照用", compact.description, cmd("compact").description)
        // 「无功能」的会话核心不报 loop：不列
        assertEquals(order - "loop", SlashCommands.merge(listOf(compact, clear), texts = texts).map { it.name })
        assertEquals(listOf("resume"), cmd("sessions").aliases)
        assertEquals(listOf("settings"), cmd("config").aliases)
    }

    @Test
    fun whenTheCoreReportsOneOfOursTheCoresWinsAndThereIsOnlyOne() {
        val coreStop = AvailableCommand("stop", "Stop it all ⏹", null)
        val extra = AvailableCommand("zzz-新命令", "核心以后加的", null)
        val merged = SlashCommands.merge(listOf(compact, coreStop, extra), texts = texts)
        assertEquals(order - "clear" - "loop" + "zzz-新命令", merged.map { it.name })
        val stop = merged.first { it.name == "stop" }
        assertNull("核心报了：交给核心办", stop.app)
        assertEquals("Stop it all ⏹", stop.description)
    }

    @Test
    fun linesAreReadLikeTheTerminal() {
        assertEquals(SlashLine.Command(cmd("stop"), null), SlashCommands.read("/stop", all))
        assertEquals(SlashLine.Command(cmd("stop"), null), SlashCommands.read("  /stop  ", all))
        assertEquals("不带字的命令后面跟了字：一句话", SlashLine.Talk, SlashCommands.read("/stop 了吗？🙂", all))
        assertEquals("换行后面的也算字", SlashLine.Talk, SlashCommands.read("/stop\n第二行", all))
        assertEquals("别名", SlashLine.Command(cmd("sessions"), null), SlashCommands.read("/resume", all))
        assertEquals(SlashLine.Command(cmd("rename"), "回文 改名📝"), SlashCommands.read("/rename 回文 改名📝", all))
        assertEquals(SlashLine.Command(cmd("model"), "deepseek-v4.1-flash"), SlashCommands.read("/model deepseek-v4.1-flash", all))
        assertEquals("不带字的命令", SlashLine.Talk, SlashCommands.read("/status 怎么样", all))
        val newWith = SlashCommands.read("/new full", all) as SlashLine.Command
        assertEquals(AppRun.NEW, newWith.command.app)
        assertEquals("full", newWith.words)
        assertEquals("带字的核心命令", SlashLine.Command(cmd("compact"), "只留结论 📌"), SlashCommands.read("/compact 只留结论 📌", all))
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
        assertEquals(order, CommandMenu.match("/", all)?.map { it.name })
        // 名字（别名）开头的在前、照表里的次序，别的模糊对得上的在后、越像越前（终端 commands.rs 的 filter；期望的次序是把核心 db049de 的
        // fuzzy.rs 原样编成小程序、照同一张表和别名跑出来的，h140/logs/rust-fuzzy-out.txt 的 menu 那几行）
        assertEquals(listOf("new", "undo", "rename", "config", "sessions"), CommandMenu.match("/n", all)?.map { it.name })
        assertEquals("照表里的次序", listOf("clear", "compact", "config", "copy"), CommandMenu.match("/c", all)?.map { it.name })
        assertEquals(
            listOf("edit", "effort", "export", "undo", "restore", "redo", "rename", "new", "delete", "sessions", "config", "clear", "preset", "files", "model"),
            CommandMenu.match("/e", all)?.map { it.name },
        )
        assertEquals("字不必挨着（原来整串含着的才列）", listOf("compact"), CommandMenu.match("/cmp", all)?.map { it.name })
        assertEquals("/model ", CommandMenu.fill(cmd("model")))
        assertNull("打全了：可以直接发", CommandMenu.match("/stop", all))
        assertEquals("不带参数的提示：填进去就能发", "/new", CommandMenu.fill(cmd("new")))
        assertEquals("/stop", CommandMenu.fill(cmd("stop")))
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

    private val models = listOf(
        io.github.miyu_agent.litemiyu.acp.SelectOption("relay/opencode-go/deepseek-v4.1-flash", "opencode-go/deepseek-v4.1-flash", null, "relay"),
        io.github.miyu_agent.litemiyu.acp.SelectOption("demo/deepseek-chat", "deepseek-chat", null, "demo"),
        io.github.miyu_agent.litemiyu.acp.SelectOption("other/deepseek-chat", "deepseek-chat", null, "other"),
        io.github.miyu_agent.litemiyu.acp.SelectOption("中转🚀/gpt-5", "gpt-5", null, "中转🚀"),
    )

    @Test
    fun modelNamesMatchLikeTheTerminal() {
        assertEquals("全名", "demo/deepseek-chat", OptionPick.model("demo/deepseek-chat", models))
        assertEquals("全名，不分大小写、标点", "demo/deepseek-chat", OptionPick.model("Demo / DeepSeek Chat", models))
        assertEquals("只写模型名", "relay/opencode-go/deepseek-v4.1-flash", OptionPick.model("opencode-go/deepseek-v4.1-flash", models))
        assertEquals("带表情的供应商", "中转🚀/gpt-5", OptionPick.model("gpt-5", models))
        assertNull("两家都有：开列表", OptionPick.model("deepseek-chat", models))
        assertNull("对不上：开列表", OptionPick.model("没有这个", models))
        val levels = listOf(
            io.github.miyu_agent.litemiyu.acp.SelectOption("default", "继承默认设置", null, null),
            io.github.miyu_agent.litemiyu.acp.SelectOption("high", "高", null, null),
        )
        assertEquals("high", OptionPick.effort("HIGH", levels))
        assertEquals("high", OptionPick.effort("高", levels))
        assertNull(OptionPick.effort("max", levels))
    }

    @Test
    fun renameAndCopyLikeTheTerminal() {
        // 只打 /rename：主线 MV-3 起不让 AI 起标题，交回 null（对话页照终端说一句用法）
        assertNull(OptionPick.retitle(null))
        assertEquals(Retitle.Clear, OptionPick.retitle("-"))
        assertEquals(Retitle.To("回文 改名📝"), OptionPick.retitle("回文 改名📝"))
        fun footer(key: String, answer: String) = ChatItem.Footer(key, null, null, null, TurnOutcome.Done, answer = answer)
        assertEquals("第二轮的回答🙂", OptionPick.lastAnswer(listOf(footer("a", "第一轮"), footer("b", "第二轮的回答🙂"), footer("c", ""))))
        assertNull(OptionPick.lastAnswer(emptyList()))
    }
}
