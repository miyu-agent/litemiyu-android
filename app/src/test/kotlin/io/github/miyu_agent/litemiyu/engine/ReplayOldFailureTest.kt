package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.TurnUsage
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 旧会话里出错的一轮重放（核心 AD-60：明细 `turn` 另带 `error`）：应用照核心给的 `message` 画、不认分类的名字。主线 U-3 删了
 * 「卡住」（`stalled`）这一类，旧日志里还记着的照日志原样交 `data.class`；它不是附件的问题，照一轮出错画核心的话。
 * 形状照模拟器上核心 9ea3000 重放一份改成 `stalled` 的旧日志（帮手一百一十三，h113/runs/u3-log-stalled.jsonl）。
 */
class ReplayOldFailureTest {
    private val t = Transcript { 0L }

    private fun replayedFailure(message: String, cls: String): TurnOutcome {
        t.userMessage("SCENE-500 再试一次🙂")
        t.turnUsage(
            checkNotNull(
                TurnUsage.parse(
                    JSONObject().put("parts", org.json.JSONArray().put("07:41").put("magpie/opencode-go/deepseek-v4.1-flash"))
                        .put("model", "magpie/opencode-go/deepseek-v4.1-flash")
                        .put("error", JSONObject().put("message", message).put("data", JSONObject().put("class", cls))),
                ),
            ),
        )
        return t.snapshot().filterIsInstance<ChatItem.Footer>().last().outcome
    }

    @Test
    fun anOldStalledFailureIsDrawnWithTheCoreWords() {
        val o = replayedFailure("空闲超时：180 秒没有收到新的内容", "stalled") as TurnOutcome.Failed
        assertEquals("空闲超时：180 秒没有收到新的内容", o.message)
        assertEquals("stalled", o.errorClass)
        assertNull(AttachProblem.of(o.message, o.errorClass))
    }

    @Test
    fun aTemporaryErrorToo() {
        val o = replayedFailure("HTTP 500: fake provider error 500 😵", "retryable") as TurnOutcome.Failed
        assertEquals(TurnOutcome.Failed("HTTP 500: fake provider error 500 😵", "retryable"), o)
        assertNull(AttachProblem.of(o.message, o.errorClass))
    }
}
