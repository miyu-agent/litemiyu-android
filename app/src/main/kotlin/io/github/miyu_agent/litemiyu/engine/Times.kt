package io.github.miyu_agent.litemiyu.engine

import java.text.ParseException
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/** 核心给的时刻（RFC 3339，例如 `2026-12-02T17:42:27.21Z`）。 */
object Times {
    // SimpleDateFormat 不是线程安全的，造一个又不便宜（会话抽屉一屏要读几十个）：每条线程一个。
    private val format = object : ThreadLocal<SimpleDateFormat>() {
        override fun initialValue() = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.ROOT).apply {
            timeZone = TimeZone.getTimeZone("UTC")
            isLenient = false
        }
    }
    private val offsetPattern = Regex("""([+-])(\d{2}):(\d{2})""")

    /**
     * 换成毫秒（UTC）。只认到秒，小数秒不要；时区只认 `Z` 和 `±hh:mm`。读不懂的是 null。
     * Android 7（API 24）没有 java.time，用 SimpleDateFormat。
     */
    fun parse(text: String?): Long? {
        if (text == null || text.length < 20 || text[10] != 'T') return null
        val base = try {
            format.get()!!.parse(text.substring(0, 19))?.time ?: return null
        } catch (_: ParseException) {
            return null
        }
        var i = 19
        if (i < text.length && text[i] == '.') {
            i++
            while (i < text.length && text[i].isDigit()) i++
        }
        val zone = text.substring(i)
        if (zone == "Z" || zone == "z") return base
        val m = offsetPattern.matchEntire(zone) ?: return null
        val offset = (m.groupValues[2].toLong() * 60 + m.groupValues[3].toLong()) * 60_000
        return if (m.groupValues[1] == "+") base - offset else base + offset
    }
}
