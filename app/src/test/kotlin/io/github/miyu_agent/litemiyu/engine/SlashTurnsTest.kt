package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.AvailableCommand
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `/undo`、`/restore`、`/redo`、`/edit`、`/delete`、`/export` 在各种状态下怎么办，核心报的命令一轮在跑时怎么交（h102；照终端
 * `lm2-ui/src/app/keys.rs` 的 `run`、`undo.rs`、`redo.rs`、`sessions.rs`、`core/engine.rs`）。
 */
class SlashTurnsTest {
    private fun facts(
        untouched: Boolean = false,
        running: Boolean = false,
        queued: Long? = null,
        restorable: Boolean = false,
        redoable: Boolean = true,
        lastEditable: String? = "u2",
    ) = SlashTurns.Facts(untouched, running, queued, restorable, redoable, lastEditable)

    @Test
    fun undoTakesBackTheNewestQueuedFirstThenTheLastTurn() {
        assertEquals(TurnPlan.Undo, SlashTurns.plan(AppRun.UNDO, facts()))
        assertEquals("有排着的：先退回最新一条（在跑也行）", TurnPlan.Withdraw(7), SlashTurns.plan(AppRun.UNDO, facts(running = true, queued = 7)))
        assertEquals(TurnPlan.Refuse(Refusal.TURN_RUNNING), SlashTurns.plan(AppRun.UNDO, facts(running = true)))
        assertEquals(TurnPlan.Refuse(Refusal.NOTHING_TO_REVERT), SlashTurns.plan(AppRun.UNDO, facts(untouched = true)))
    }

    @Test
    fun restoreOnlyWhenThereIsSomethingToRestore() {
        assertEquals(TurnPlan.Restore, SlashTurns.plan(AppRun.RESTORE, facts(restorable = true)))
        assertEquals(TurnPlan.Refuse(Refusal.NOTHING_TO_UNREVERT), SlashTurns.plan(AppRun.RESTORE, facts()))
        assertEquals(TurnPlan.Refuse(Refusal.NOTHING_TO_UNREVERT), SlashTurns.plan(AppRun.RESTORE, facts(untouched = true, restorable = true)))
        assertEquals("在恢复、在撤回：核心在忙", TurnPlan.Refuse(Refusal.TURN_RUNNING), SlashTurns.plan(AppRun.RESTORE, facts(running = true, restorable = true)))
    }

    @Test
    fun redoAndEditLikeTheTerminal() {
        assertEquals(TurnPlan.Redo, SlashTurns.plan(AppRun.REDO, facts()))
        assertEquals(TurnPlan.Refuse(Refusal.TURN_RUNNING), SlashTurns.plan(AppRun.REDO, facts(running = true)))
        assertEquals("最后一轮不是你说的话开的", TurnPlan.Refuse(Refusal.NOT_REDOABLE), SlashTurns.plan(AppRun.REDO, facts(redoable = false)))
        assertEquals(TurnPlan.Refuse(Refusal.NOT_REDOABLE), SlashTurns.plan(AppRun.REDO, facts(untouched = true)))
        assertEquals(TurnPlan.Edit("u2"), SlashTurns.plan(AppRun.EDIT, facts()))
        assertEquals(TurnPlan.Refuse(Refusal.TURN_RUNNING), SlashTurns.plan(AppRun.EDIT, facts(running = true)))
        assertEquals(TurnPlan.Refuse(Refusal.NOT_REDOABLE), SlashTurns.plan(AppRun.EDIT, facts(lastEditable = null)))
    }

    @Test
    fun deleteAsksAndExportOpensButNotOnAnUntouchedSession() {
        assertEquals("在跑的也问（同抽屉里的删除）", TurnPlan.AskDelete, SlashTurns.plan(AppRun.DELETE, facts(running = true)))
        assertEquals(TurnPlan.Refuse(Refusal.NOTHING_TO_DELETE), SlashTurns.plan(AppRun.DELETE, facts(untouched = true)))
        assertEquals("在跑也导出（终端同）", TurnPlan.Export, SlashTurns.plan(AppRun.EXPORT, facts(running = true)))
        assertEquals(TurnPlan.Refuse(Refusal.NOTHING_TO_EXPORT), SlashTurns.plan(AppRun.EXPORT, facts(untouched = true)))
    }

    private fun user(key: String, turn: Long?) = ChatItem.User(key, "说的一句🙂 $key", 0, turn = turn)

    @Test
    fun editTakesTheLastThingYouSaidIfItCanBeTakenBack() {
        val woke = ChatItem.Woke("w", listOf("循环 · 看看 CI 有没有过 🚀"))
        assertEquals("u2", SlashTurns.lastEditable(listOf(user("u1", 3), user("u2", 9))))
        assertNull("核心自己开的一轮在后面：够不着", SlashTurns.lastEditable(listOf(user("u1", 3), woke)))
        assertNull("没有轮号的（斜杠命令开的）", SlashTurns.lastEditable(listOf(user("u1", 3), user("u2", null))))
        assertNull(SlashTurns.lastEditable(emptyList()))
    }

    @Test
    fun whatEachCoreCanDo() {
        assertTrue(SlashCommands.available(AppRun.UNDO, undo = true, restore = false, rename = false))
        assertFalse("旧的核心不能撤回：不列", SlashCommands.available(AppRun.EDIT, undo = false, restore = true, rename = true))
        assertFalse(SlashCommands.available(AppRun.RESTORE, undo = true, restore = false, rename = true))
        assertTrue(SlashCommands.available(AppRun.RESTORE, undo = true, restore = true, rename = false))
        assertFalse(SlashCommands.available(AppRun.RENAME, undo = true, restore = true, rename = false))
        assertTrue(SlashCommands.available(AppRun.EXPORT, undo = false, restore = false, rename = false))
        val texts: (AppRun) -> Pair<String, String?> = { it.name to null }
        val names = SlashCommands.merge(emptyList(), has = { SlashCommands.available(it, undo = false, restore = false, rename = true) }, texts = texts).map { it.name }
        assertFalse(names.contains("undo") || names.contains("redo") || names.contains("edit") || names.contains("restore"))
        assertTrue(names.containsAll(listOf("delete", "export", "stop")))
    }

    private val core = listOf(
        AvailableCommand("compact", "立即压缩上下文", "给摘要的要求"),
        AvailableCommand("clear", "清空上下文", null),
        AvailableCommand("loop", "循环执行", "[[<间隔>] <要说的话> | off]"),
    )

    @Test
    fun coreCommandsWhileATurnRunsLikeTheTerminal() {
        fun line(text: String, running: Boolean = true, now: Boolean = true) = SlashCommands.coreLine(text, core, running, now)
        assertEquals("闲着照常交", CoreLine.SEND, line("/compact", running = false))
        assertEquals(CoreLine.REFUSE, line("/compact"))
        assertEquals(CoreLine.REFUSE, line("/compact 只留结论 📌"))
        assertEquals(CoreLine.REFUSE, line("  /clear  "))
        assertEquals("一句话不是命令", CoreLine.SEND, line("/clear 一下这个文件夹"))
        assertEquals("循环当场停", CoreLine.STOP_LOOP, line("/loop off"))
        assertEquals(CoreLine.STOP_LOOP, line("/loop STOP"))
        assertEquals(CoreLine.STOP_LOOP, line("/loop clear"))
        assertEquals("旧核心停不了：照排", CoreLine.SEND, line("/loop off", now = false))
        assertEquals("开循环的排着，这一轮完了交", CoreLine.SEND, line("/loop 5m 看看 CI 有没有过 🚀"))
        assertEquals("核心没报的不管", CoreLine.SEND, SlashCommands.coreLine("/compact", emptyList(), running = true, loopStopsNow = true))
        assertEquals(CoreLine.SEND, line("你好"))
    }
}
