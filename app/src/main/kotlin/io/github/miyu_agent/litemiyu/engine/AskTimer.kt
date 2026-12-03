package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.SettingItem
import java.util.Locale

/**
 * 确认的倒计时（终端「4:56 后自动拒绝」，miyu-web `countdown`）。ACP 的 session/request_permission 里没有期限：核心照配置的
 * `permission.confirm.timeout`（出厂 300 秒，0 是一直等）从问的那一刻算，到点替人拒、收回请求。这个键经 `litemiyu/settings`
 * 交给应用（约定第 1 版的键），抽屉照「请求到的时刻 + 它」算，和核心差的是请求在路上的那几毫秒。
 */
object AskTimer {
    const val KEY = "permission.confirm.timeout"

    /** 核心给的设置里等多久（秒）；没取到、读不懂的 null。 */
    fun timeoutOf(items: List<SettingItem>?): Long? {
        val v = items?.firstOrNull { it.key == KEY }?.value ?: return null
        return (v as? Number)?.toLong() ?: (v as? String)?.toLongOrNull()
    }

    /** 还剩多久：`4:32`，一小时以上 `1:04:32`；过了的 `0:00`。不倒计时的（没取到、0、没有到达时刻）null。 */
    fun left(arrivedAt: Long, timeoutSec: Long?, now: Long): String? {
        if (timeoutSec == null || timeoutSec <= 0 || arrivedAt <= 0) return null
        val ms = arrivedAt + timeoutSec * 1000 - now
        val sec = ((ms + 999) / 1000).coerceAtLeast(0)
        val h = sec / 3600
        val m = (sec % 3600) / 60
        val s = sec % 60
        return if (h > 0) String.format(Locale.ROOT, "%d:%02d:%02d", h, m, s) else String.format(Locale.ROOT, "%d:%02d", m, s)
    }
}
