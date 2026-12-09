package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.SlashResult
import io.github.miyu_agent.litemiyu.acp.TurnUsage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/**
 * 找这一轮的脚注不再每次扫整份列表（[footerOfTurn]，NJ-1）：同一串事件分别交给现在的 [turnUsage] 和改以前的写法（[oldTurnUsage]，原样抄在
 * 下面），每一步以后两份列表逐项相等；每次交用量以前 [footerOfTurn] 和 `items.indexOfLast { it.key == "f$turn" }` 相等。
 * 事件里有重放的轮、现场的轮、排队的下一轮、早到的用量、出错的轮、思考、工具（晚到的更新、撤掉的一步）、`/compact`、`/clear`、
 * 子代理（切进去时在跑、往子代理说的话）、撤回（[dropFrom]）以后重做、整份清空、压缩的说明。
 */
class TranscriptUsageScanTest {
    /** 改以前的 [turnUsage]（main 1ab12d8 的 Transcript.kt），只为对照。 */
    private fun Transcript.oldTurnUsage(usage: TurnUsage) {
        if (turn == 0 || turn == slashDone) return
        val last = lastFooterKey
        lastFooterKey = null
        if (last != null) {
            val at = items.indexOfLast { it.key == last }
            val f = items.getOrNull(at) as? ChatItem.Footer
            if (f != null && f.usage == null) {
                items[at] = f.copy(usage = usage)
                return
            }
        }
        if (turnStartedAt != null) {
            earlyUsage = usage
            return
        }
        val key = "f$turn"
        val at = items.indexOfLast { it.key == key }
        if (at >= 0) {
            items[at] = (items[at] as ChatItem.Footer).copy(usage = usage)
            return
        }
        closeLive()
        val outcome = usage.errorMessage?.let { TurnOutcome.Failed(it, usage.errorClass) } ?: TurnOutcome.Done
        items.add(ChatItem.Footer(key, null, usage.model, null, outcome, usage, turnAnswer.toString()))
    }

    private var now = 1_000L
    private var checks = 0

    private fun usage(n: Int, error: Boolean = false) = TurnUsage(
        listOf("21:${n % 60}", "magpie · opencode-go/deepseek-v4.1-flash", "↑${n}k ↓${n * 3}"), null, "magpie/opencode-go/deepseek-v4.1-flash",
        n / 10.0, n.toLong(), null, null, null, null,
        errorMessage = if (error) "请求失败：上游返回 529（过载）😵" else null, errorClass = if (error) "overloaded" else null,
    )

    private fun tool(id: String) = Step(id, StepKind.COMMAND, "shell", "Run grep -n 长路径", "grep -n TODO /data/user/0/io.github.miyu_agent.litemiyu/files/工作区/很长的目录/文件.kt",
        null, null, StepStatus.RUNNING, "", emptyList(), null, now, null)

    /** 两份 [Transcript]：甲用现在的、乙用原来的；[op] 对两份各做一遍，做完比。 */
    private inner class Pair2 {
        val a = Transcript { now }
        val b = Transcript { now }

        fun both(op: Transcript.() -> Unit) {
            val ea = runCatching { a.op() }.exceptionOrNull()
            val eb = runCatching { b.op() }.exceptionOrNull()
            assertEquals(eb?.javaClass, ea?.javaClass)
            same()
        }

        fun usage(u: TurnUsage) {
            val ref = a.items.indexOfLast { it.key == "f${a.turn}" }
            assertEquals(ref, a.footerOfTurn())
            checks++
            // 随机的一串里有真的不会这样来的先后（例如回答在长时撤掉前面一段的一步），两边一样出错也算一样
            val ea = runCatching { a.turnUsage(u) }.exceptionOrNull()
            val eb = runCatching { b.oldTurnUsage(u) }.exceptionOrNull()
            assertEquals(eb?.javaClass, ea?.javaClass)
            same()
        }

        fun same() {
            assertEquals(b.items, a.items)
            assertEquals(b.turn, a.turn)
            assertEquals(b.lastFooterKey, a.lastFooterKey)
            assertEquals(b.earlyUsage, a.earlyUsage)
        }

        fun lastUser(): String? = (a.items.lastOrNull() as? ChatItem.User)?.key
    }

    @Test
    fun aLongReplayGivesTheSameFootersAsBefore() {
        val p = Pair2()
        for (n in 1..400) {
            p.both { userMessage("第 $n 句：看看这个文件 🙂", coreTurn = n.toLong()) }
            p.both { thoughtChunk("先想一想……") }
            p.both { toolCall(tool("$n/a")) }
            p.both { toolUpdate("$n/a", { it.copy(status = StepStatus.DONE, endedAt = now) }, { tool("$n/a") }) }
            p.both { messageChunk("## 结果 $n\n\n一段回答😀\n\n```kotlin\nval x = $n\n```\n") }
            if (n % 25 == 0) p.both { compactionNote(NoticeKind.INFO, "上下文已压缩：6517 → 1813。", 6517, 1813) }
            p.usage(usage(n, error = n % 37 == 0))
        }
        p.both { snapshot() }
        assertEquals(400, p.a.items.count { it is ChatItem.Footer && it.usage != null })
    }

    @Test
    fun liveQueuedEarlySlashUndoClearAndAgentsGiveTheSameAsBefore() {
        val p = Pair2()
        // 现场的一轮，用量在回答之后到
        p.both { userMessage("一", live = true) }
        p.both { messageChunk("好") }
        p.both { finishTurn(TurnOutcome.Done, "fake/m1") }
        p.usage(usage(1))
        // 排着的下一轮先开始了，上一轮的用量才到
        p.both { userMessage("二", live = true) }
        p.both { finishTurn(TurnOutcome.Done, "fake/m1") }
        p.both { userMessage("三", live = true) }
        p.usage(usage(2))
        // 早到的用量
        p.usage(usage(3))
        p.both { finishTurn(TurnOutcome.Done, "fake/m1") }
        p.usage(usage(4))
        // 同一轮的用量来两次（第二次改已有的脚注）
        p.usage(usage(5))
        // /compact
        p.both { userMessage("/compact", live = true, command = true) }
        p.both { messageChunk("上下文已压缩：6517 → 1813。", SlashResult("compact", "compacted", 6517, 1813)) }
        p.both { finishTurn(TurnOutcome.Done, "fake/m1") }
        p.usage(usage(6))
        // 撤回第二轮以后重做
        p.both { dropFrom("u2") }
        p.usage(usage(7))
        p.both { userMessage("二（重做）", live = true) }
        p.both { finishTurn(TurnOutcome.Failed("出错了😵", null), "fake/m1") }
        p.usage(usage(8, error = true))
        // 子代理：切进去时在跑、往它说的话
        p.both { resumeRunning(now) }
        p.both { heard("再查一下 🚀", null, now, inTurn = true) }
        p.both { finishTurn(TurnOutcome.Done, "fake/m1") }
        p.usage(usage(9))
        // 清空以后从头再来（轮号归零）
        p.both { clear() }
        p.usage(usage(10))
        p.both { userMessage("清空以后的第一句", coreTurn = 1) }
        p.usage(usage(11))
        p.both { wokeTurn(listOf("定时的任务醒了"), live = false) }
        p.usage(usage(12))
        assertTrue(checks >= 12)
    }

    /** 随机的一串事件（种子固定）：每一步以后两份逐项相等。 */
    @Test
    fun randomEventStreamsGiveTheSameAsBefore() {
        repeat(300) { seed ->
            val r = Random(seed)
            val p = Pair2()
            var tools = 0
            val users = ArrayList<String>()
            repeat(300) {
                now += r.nextLong(1, 2_000)
                // 随机数都在交给两份以前取好：两份做的是同一件事
                val coin = r.nextBoolean()
                val small = r.nextInt(10)
                when (r.nextInt(22)) {
                    0, 1 -> { val core = r.nextLong(1, 50); p.both { userMessage("第 ${turn + 1} 句🙂", coreTurn = core) }; p.lastUser()?.let(users::add) }
                    2 -> { p.both { userMessage("现场的一句😀", live = true) }; p.lastUser()?.let(users::add) }
                    3 -> p.both { wokeTurn(listOf("醒了"), live = coin) }
                    4, 5 -> p.both { messageChunk(if (coin) "一段回答\n\n" else "接着写，中文和表情🍎") }
                    6 -> p.both { thoughtChunk("想一想") }
                    7, 8 -> { val id = "t${tools++}"; p.both { toolCall(tool(id)) } }
                    9 -> if (tools > 0) { val id = "t${r.nextInt(tools)}"; p.both { toolUpdate(id, { it.copy(status = StepStatus.DONE) }, { tool(id) }) } }
                    10 -> if (tools > 0) { val id = "t${r.nextInt(tools)}"; p.both { discardStep(id) } }
                    11, 12 -> p.both { finishTurn(if (small < 2) TurnOutcome.Cancelled else TurnOutcome.Done, "fake/m1") }
                    13, 14, 15 -> p.usage(usage(r.nextInt(1000), error = small == 0))
                    16 -> p.both { userMessage("/compact", live = true, command = true) }
                    17 -> p.both { messageChunk("上下文已清空。", SlashResult("clear", "cleared")) }
                    18 -> if (users.isNotEmpty() && small < 3) { val k = users[r.nextInt(users.size)]; p.both { if (turnStartedAt == null) dropFrom(k) } }
                    19 -> if (small == 0) p.both { clear() }
                    20 -> p.both { resumeRunning(now) }
                    21 -> p.both { snapshot() }
                }
            }
        }
        assertTrue(checks > 5_000)
    }
}
