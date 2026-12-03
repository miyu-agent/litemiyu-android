package io.github.miyu_agent.litemiyu.ui.chat

import java.util.Locale

/** 对话页上的数和几行字的写法（照终端界面）。 */
object Format {
    /** token 数：1234 → 1.2k，128000 → 128k，1000000 → 1M。 */
    fun tokens(n: Long): String = when {
        n < 1_000 -> n.toString()
        n < 1_000_000 -> trim(n / 1_000.0) + "k"
        else -> trim(n / 1_000_000.0) + "M"
    }

    /** 百分比：不到 10 的留一位小数（0.5、4.2），以上取整。 */
    fun percent(used: Long, size: Long): String {
        if (size <= 0) return "0"
        val p = used * 100.0 / size
        return if (p < 10) trim(p) else p.toLong().toString()
    }

    private fun trim(v: Double): String {
        val s = String.format(Locale.ROOT, "%.1f", v)
        return s.removeSuffix(".0")
    }

    /** 脚注里的用时：不到一分钟写 8.4s，以上写 1m 3s。 */
    fun elapsed(ms: Long): String = if (ms < 60_000) {
        String.format(Locale.ROOT, "%.1fs", ms / 1000.0)
    } else {
        clock((ms + 500) / 1000)
    }

    /** 收起那一行末尾的用时：整秒，不到一秒的写 1s。 */
    fun seconds(ms: Long): String = clock(maxOf(1L, (ms + 500) / 1000))

    private fun clock(totalSeconds: Long): String {
        val m = totalSeconds / 60
        val s = totalSeconds % 60
        return when {
            m == 0L -> "${s}s"
            m < 60 -> "${m}m ${s}s"
            else -> "${m / 60}h ${m % 60}m"
        }
    }

    /** 核心给的原始的数照本地习惯分组（27100 → 27,100）；带小数的留一位。明细里用，不换算单位。 */
    fun plain(n: Long): String = java.text.NumberFormat.getIntegerInstance().format(n)

    fun plain(v: Double): String =
        if (v == Math.rint(v)) plain(v.toLong()) else java.text.NumberFormat.getNumberInstance().apply { maximumFractionDigits = 1 }.format(v)

    /** 旧的核心（不带用量明细）报的花费：照第一版的写法。带明细的核心自己写好了字（`cost`）。 */
    fun money(amount: Double, currency: String): String =
        if (currency == "USD") String.format(Locale.ROOT, "$%.5f", amount) else String.format(Locale.ROOT, "%.5f %s", amount, currency)
}
