package io.github.miyu_agent.litemiyu.acp

import org.json.JSONObject

/**
 * 核心的用量明细（docs/01-设置扩展方法.md「用量明细」）：`usage_update` 的 `_meta.litemiyu` 里带的 `turn`、`session`。
 * 数怎么算、怎么写成字只在核心里有一份：[TurnUsage.parts]、[SessionUsage.parts] 是核心写好的每一段字，应用照次序显示；
 * 其余的是原始的数，给点开看明细用，核心拿不到的是 null。核心不带这个扩展时（旧的核心）这一格是 null。
 */
data class UsageMeta(val turn: TurnUsage?, val session: SessionUsage?) {
    companion object {
        /** 读 `usage_update` 那个对象的 `_meta.litemiyu`；没有、读不懂的交回 null，不抛异常。 */
        fun parse(update: JSONObject): UsageMeta? {
            val o = update.obj("_meta")?.obj("litemiyu") ?: return null
            val turn = o.obj("turn")?.let(TurnUsage::parse)
            val session = o.obj("session")?.let(SessionUsage::parse)
            return if (turn == null && session == null) null else UsageMeta(turn, session)
        }
    }
}

/** 一轮结束时那一行：`时间 · 供应商/模型 · 用时 · 这一轮的 token（缓存命中率）· 每秒 token`。 */
data class TurnUsage(
    val parts: List<String>,
    val startedAt: String?,
    val model: String?,
    val seconds: Double?,
    val input: Long?,
    val output: Long?,
    val cacheRead: Long?,
    val cacheWrite: Long?,
    val tokensPerSecond: Double?,
    /**
     * 重放时出错的那一轮另带的 `error`（docs/01 第二十二节，核心 AD-60）：和现场 session/prompt 回的错误同样的话 [errorMessage]、
     * 分类 [errorClass]（`data.class`）。现场的和别的轮没有。
     */
    val errorMessage: String? = null,
    val errorClass: String? = null,
) {
    companion object {
        fun parse(o: JSONObject): TurnUsage? {
            val parts = o.arr("parts")?.strings() ?: return null
            val err = o.obj("error")
            return TurnUsage(
                parts = parts,
                startedAt = o.str("startedAt"),
                model = o.str("model"),
                seconds = o.double("seconds"),
                input = o.long("input"),
                output = o.long("output"),
                cacheRead = o.long("cacheRead"),
                cacheWrite = o.long("cacheWrite"),
                tokensPerSecond = o.double("tokensPerSecond"),
                errorMessage = err?.str("message"),
                errorClass = err?.obj("data")?.str("class"),
            )
        }
    }
}

/** 会话的累计：输入框下面那一行右边的几段（圆环另画），和点开看的明细。 */
data class SessionUsage(
    val parts: List<String>,
    val context: ContextUsage?,
    val total: Long?,
    val input: Long?,
    val output: Long?,
    val cacheRead: Long?,
    val cacheWrite: Long?,
    val cost: String?,
    /** 这个会话压缩了几次（清空也算，同终端）；核心 16b6a07 起有，旧的核心是 null。 */
    val compactions: Long? = null,
    /** 意外断了几次缓存（这一次开着时看着发出去的请求，载入以后从 0 数起）；核心 16b6a07 起有。 */
    val cacheBreaks: Long? = null,
) {
    companion object {
        fun parse(o: JSONObject): SessionUsage? {
            val parts = o.arr("parts")?.strings() ?: return null
            return SessionUsage(
                parts = parts,
                context = o.obj("context")?.let(ContextUsage::parse),
                total = o.long("total"),
                input = o.long("input"),
                output = o.long("output"),
                cacheRead = o.long("cacheRead"),
                cacheWrite = o.long("cacheWrite"),
                cost = o.str("cost"),
                compactions = o.long("compactions"),
                cacheBreaks = o.long("cacheBreaks"),
            )
        }
    }
}

/** 上下文：用了多少、窗口多大（token），压缩触发线（百分比），卡住没有。 */
data class ContextUsage(val used: Long, val window: Long?, val compactionLine: Int?, val state: ContextState?) {
    companion object {
        fun parse(o: JSONObject): ContextUsage? {
            val used = o.long("used") ?: return null
            return ContextUsage(used, o.long("window"), o.int("compactionLine"), o.str("state")?.let(ContextState::of))
        }
    }
}

/** `context.state`：正在压缩、超过窗口、压缩失败；认不得的值记成 [OTHER]（照错误色画，不崩）。 */
enum class ContextState {
    COMPACTING, OVER, FAILED, OTHER;

    companion object {
        fun of(s: String): ContextState = when (s) {
            "compacting" -> COMPACTING
            "over" -> OVER
            "failed" -> FAILED
            else -> OTHER
        }
    }
}
