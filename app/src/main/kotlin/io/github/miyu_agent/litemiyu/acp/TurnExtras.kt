package io.github.miyu_agent.litemiyu.acp

import org.json.JSONObject

// 核心为 Android 补的几样（docs/01「撤回一轮」「核心经 ACP 补报的几样」）：轮号、撤回的回答、叫醒的一轮的起止、重试的进度。

/** `_meta.litemiyu.turn`（session/prompt 的回答、出错的 `error.data`、重放的 user_message_chunk 里）；没有的是 null。 */
internal fun turnOf(o: JSONObject?): Long? = o?.obj("_meta")?.obj("litemiyu")?.long("turn")

/** `_litemiyu/session/restore` 的回答：恢复的那一轮的轮号，[more] 是还能不能再恢复一次。 */
data class RestoreResult(val turn: Long?, val more: Boolean)

/**
 * `_litemiyu/session/undo` 的回答：撤掉的几轮的轮号（从早到晚）、头一轮开头你说的话（内容块，形状同重放）、一起撤掉的压缩、清空、
 * 停掉的后台任务的个数。
 */
data class UndoResult(val turns: List<Long>, val prompt: List<ContentBlock>, val compactions: Int, val clears: Int, val jobs: Int) {
    companion object {
        fun parse(o: JSONObject): UndoResult {
            val turns = need(o.arr("turns"), "turns")
            val undid = o.obj("undid")
            return UndoResult(
                (0 until turns.length()).mapNotNull { (turns.opt(it) as? Number)?.toLong() },
                o.arr("prompt")?.objects()?.map(ContentBlock::parse).orEmpty(),
                undid?.int("compactions") ?: 0,
                undid?.int("clears") ?: 0,
                undid?.int("jobs") ?: 0,
            )
        }
    }
}

/**
 * 叫醒它的一条回报：[kind] 是 command、agent、message、lines，别的会话发来的话 `session`、它空了 `idle`（核心 AD-54 起，[session] 是
 * 那个会话的完整编号）；[line] 是终端正文里那一行的字（核心照界面语言写好）。
 */
data class WokeCause(val kind: String, val job: String?, val title: String, val line: String, val session: String? = null)

/**
 * `_litemiyu/session/woke`：核心自己开的一轮（后台命令做完、子代理交回报告……）开始了（[started] 为真，带 [causes]），或者结束了
 * （带 [stopReason]；出错结束的 [stopReason] 是 `error`，[errorMessage]、[errorClass] 同 session/prompt 出错时）。
 */
data class WokeNote(
    val started: Boolean,
    val turn: Long?,
    val causes: List<WokeCause>,
    val stopReason: StopReason?,
    val errorMessage: String?,
    val errorClass: String?,
) {
    companion object {
        fun parse(p: JSONObject): WokeNote? {
            val state = p.str("state") ?: return null
            if (state != "started" && state != "ended") return null
            val err = p.obj("error")
            return WokeNote(
                started = state == "started",
                turn = p.long("turn"),
                causes = causesOf(p),
                stopReason = p.str("stopReason")?.let(::StopReason),
                errorMessage = err?.str("message"),
                errorClass = err?.obj("data")?.str("class"),
            )
        }
    }
}

/** `causes` 那一格（现场 `_litemiyu/session/woke` 的 started、重放的 `_meta.litemiyu.woke` 是同一个形状）。 */
private fun causesOf(o: JSONObject): List<WokeCause> = o.arr("causes")?.objects().orEmpty().map {
    WokeCause(it.str("kind").orEmpty(), it.str("job")?.ifEmpty { null }, it.str("title").orEmpty(), it.str("line").orEmpty(), it.str("session"))
}

/**
 * 载入旧会话时重放的回报（`user_message_chunk` 另带的 `_meta.litemiyu.woke`，docs/01 第十二节，核心 AD-48 起，能力号 `replayMarks`）：
 * [causes] 同现场 started 的；[inTurn] 是这几条落在一轮进行中（现场没有叫醒的一轮，重放时也不另开）。不带标记的（你说的话）是 null。
 */
data class ReplayedWoke(val causes: List<WokeCause>, val inTurn: Boolean)

fun replayedWokeOf(update: JSONObject?): ReplayedWoke? {
    val w = update?.obj("_meta")?.obj("litemiyu")?.obj("woke") ?: return null
    return ReplayedWoke(causesOf(w), w.bool("inTurn") == true)
}

/**
 * `_litemiyu/session/retry`：要重试了（[state] 是 `waiting`，带第几次、共几次、等多久、终端那一句），模型又出字了（`resumed`），
 * 重试了还是不成（`gave_up`）。
 */
data class RetryNote(
    val state: String,
    val attempt: Int,
    val limit: Int,
    val waitMs: Long,
    val line: String,
) {
    val waiting: Boolean get() = state == WAITING

    companion object {
        const val WAITING = "waiting"
        const val RESUMED = "resumed"
        const val GAVE_UP = "gave_up"

        fun parse(p: JSONObject): RetryNote? {
            val state = p.str("state") ?: return null
            return RetryNote(state, p.int("attempt") ?: 0, p.int("limit") ?: 0, p.long("waitMs") ?: 0L, p.str("line").orEmpty())
        }
    }
}
