package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.LoopState
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * 循环、定时触发在界面上怎么写（纯函数，docs/02 第二十三节）。输入框上面那一格照终端 `ui/loop_tag.rs`：「◷ 13:07」（今天的只写时分，
 * 不是今天的写「12-06 13:07」，照本机时区），AI 还没定下一次的只画记号，搁着等撤回处理的写「循环在等撤回处理」。
 */
object LoopView {
    /** 那一格写什么。 */
    sealed interface Tag {
        /** 下一次的时刻。 */
        data class At(val text: String) : Tag

        /** 到点了、在等撤回处理。 */
        data object Held : Tag

        /** 还没定下一次：只画记号。 */
        data object Mark : Tag
    }

    fun tag(loop: LoopState, now: Long, zone: ZoneId = ZoneId.systemDefault()): Tag = when {
        loop.held -> Tag.Held
        loop.next != null -> Tag.At(at(loop.next, now, zone))
        else -> Tag.Mark
    }

    /** 时刻：今天的「13:07」，不是今天的「12-06 13:07」（终端 `loop_tag.rs` 的 `when`）。 */
    fun at(ms: Long, now: Long, zone: ZoneId = ZoneId.systemDefault()): String {
        val t = Instant.ofEpochMilli(ms).atZone(zone)
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        return if (t.toLocalDate() == today) t.format(HM) else t.format(MDHM)
    }

    /** 到下一个零点还有多久（那一格「今天」「不是今天」的写法在零点换，只在那时重算一次）。 */
    fun untilMidnight(now: Long, zone: ZoneId = ZoneId.systemDefault()): Long {
        val z = Instant.ofEpochMilli(now).atZone(zone)
        val next = z.toLocalDate().plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        return (next - now).coerceAtLeast(1000L)
    }

    /** 节奏那一项写哪一种（字在界面的资源里，照 miyu-web `schedules` 的 `every`、`when.dynamic`）。 */
    sealed interface Pace {
        data class Every(val amount: Long, val unit: Unit) : Pace
        data object ByAi : Pace
        data object Once : Pace
    }

    enum class Unit { SECONDS, MINUTES, HOURS, DAYS }

    fun pace(loop: LoopState): Pace = when {
        loop.once -> Pace.Once
        loop.fixed && loop.every != null -> every(loop.every)
        else -> Pace.ByAi
    }

    /** 间隔写成最大的整的单位（300 秒是 5 分钟，5400 秒是 90 分钟）。 */
    fun every(secs: Long): Pace.Every = when {
        secs >= 86_400 && secs % 86_400 == 0L -> Pace.Every(secs / 86_400, Unit.DAYS)
        secs >= 3600 && secs % 3600 == 0L -> Pace.Every(secs / 3600, Unit.HOURS)
        secs >= 60 && secs % 60 == 0L -> Pace.Every(secs / 60, Unit.MINUTES)
        else -> Pace.Every(secs, Unit.SECONDS)
    }

    /** 还有多久到下一次（毫秒，过了的是 0）；没定下一次、搁着的是 null。 */
    fun left(loop: LoopState, now: Long): Long? = if (loop.held) null else loop.next?.let { (it - now).coerceAtLeast(0L) }

    /** 交的那句话给人看的样子：光打 `/loop` 开的交的是出厂的英文，不给人看（[auto] 时交回 null，界面写「由 AI 自己决定」）。 */
    fun prompt(loop: LoopState): String? = loop.prompt.takeUnless { loop.auto || it.isBlank() }

    private val HM = DateTimeFormatter.ofPattern("HH:mm")
    private val MDHM = DateTimeFormatter.ofPattern("MM-dd HH:mm")
}
