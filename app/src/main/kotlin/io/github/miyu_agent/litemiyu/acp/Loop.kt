package io.github.miyu_agent.litemiyu.acp

import org.json.JSONObject

/**
 * 一个会话现在的循环或者定时触发（`_litemiyu/session/loop` 的 `loop`，docs/01 第二十节第五小节）。[pace]：`fixed`（固定间隔，带
 * [every] 秒）、`dynamic`（AI 自己定节奏）、`once`（AI 定的一次定时触发）。[auto] 是光打 `/loop` 开的（[prompt] 是出厂的英文，
 * 不给人看）。[next] 是下一次的时刻（毫秒，1970 年起；AI 还没定下一次的是 null）；[held] 是到点了、在等撤回处理；[count] 是交过几次。
 */
data class LoopState(
    val id: String,
    val pace: String,
    val every: Long?,
    val prompt: String,
    val auto: Boolean,
    val next: Long?,
    val held: Boolean,
    val count: Int,
) {
    val once: Boolean get() = pace == ONCE
    val fixed: Boolean get() = pace == FIXED

    companion object {
        const val FIXED = "fixed"
        const val DYNAMIC = "dynamic"
        const val ONCE = "once"

        /** `loop` 那一格：null（没有循环）交回 null；形状不对的也交回 null（当没有）。 */
        fun parse(o: JSONObject?): LoopState? {
            o ?: return null
            val id = o.str("id") ?: return null
            val pace = o.str("pace") ?: return null
            return LoopState(
                id = id,
                pace = pace,
                every = o.long("every"),
                prompt = o.str("prompt").orEmpty(),
                auto = o.bool("auto") == true,
                next = o.long("next"),
                held = o.bool("held") == true,
                count = o.int("count") ?: 0,
            )
        }
    }
}

/** `_litemiyu/session/notice`（docs/01 第二十三节）：核心给人看的一句提示，[key] 是这一句的编号，[text] 照核心起来时的语言。 */
data class CoreNotice(val key: String, val text: String)

object LoopApi {
    /** 状态通知（变了才发）。 */
    const val NOTE = "_litemiyu/session/loop"

    /** 核心给人看的提示。 */
    const val NOTICE = "_litemiyu/session/notice"

    /** 当场停掉一个会话的循环、定时触发（能力号 `loop` ≥ 2 的核心才有；不停在跑的这一轮）。 */
    const val STOP = "_litemiyu/session/loop/stop"

    /** 有 [STOP] 的能力号。 */
    const val STOP_VERSION = 2

    /** 一轮在跑时当场开循环（能力号 `loop` ≥ 3 的核心才有，只在 Android 的核心里有；docs/01 第三十一节）：同终端在跑时敲 `/loop`。 */
    const val START = "_litemiyu/session/loop/start"

    /** 有 [START] 的能力号。 */
    const val START_VERSION = 3
}

/** `_litemiyu/session/loop/stop` 的回答：停掉了没有（本来没有的是 false），和核心的回执（照核心的语言，同 `/loop off` 的那一句）。 */
data class LoopStopResult(val stopped: Boolean, val said: String)

/**
 * `_litemiyu/session/loop/start` 的回答：回执那一句 [said]（同 `/loop` 回执的字），[result] 是 `started`、`stopped`、`none`（同那一条的
 * `_meta.litemiyu.notice.result`）。
 */
data class LoopStartResult(val said: String, val result: String?)

/**
 * 一轮在跑时当场开循环：[words] 是 `/loop` 后面的字（`5m 看看 CI`、`看看 CI`、空字、`off`）。核心当场办、不等这一轮；读不懂、会话闲着
 * （`not_running`）、这个会话用不了循环（`loop_unavailable`）抛 [RpcException]。
 */
suspend fun AcpClient.startLoop(sessionId: String, words: String): LoopStartResult {
    val o = decode(LoopApi.START) { resultObject(LoopApi.START, call(LoopApi.START, JSONObject().put("sessionId", sessionId).put("words", words))) }
    return LoopStartResult(o.str("said").orEmpty(), o.obj("notice")?.str("result"))
}

/** 当场开循环时这个会话正好没有在跑的一轮了（`-32600`，`data.reason` 是 `not_running`）：照闲着的做法发 `/loop …`。 */
val RpcException.notRunning: Boolean
    get() = dataString("reason") == "not_running"

suspend fun AcpClient.stopLoop(sessionId: String): LoopStopResult {
    val o = decode(LoopApi.STOP) { resultObject(LoopApi.STOP, call(LoopApi.STOP, JSONObject().put("sessionId", sessionId))) }
    return LoopStopResult(o.bool("stopped") == true, o.str("said").orEmpty())
}
