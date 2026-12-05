package io.github.miyu_agent.litemiyu.ui.chat

/*
 * 输入框下面那一行（只写用量）放不下时怎么省（docs/02 第二十节，项目主人 2026-12-04 定）。这里不碰界面：给定各格的字、量宽度的办法
 * （界面上是 TextMeasurer，测试里是假的）和可用的宽度，交回放哪几格。
 */

/** 缓存命中率那一格写成什么：「缓存命中 61%」、缩成「缓存 61%」、不写。 */
internal enum class HitForm { FULL, SHORT, NONE }

/** 后台任务的入口写成什么：「1 个后台命令」，缩成图标加个数（「⌨ 1」），不写（没有后台任务时）。 */
internal enum class JobsForm { FULL, SHORT, NONE }

/** 一步：放不放累计、命中率写成什么、放不放花费、后台任务的入口写成什么。 */
internal data class UsageStep(val total: Boolean, val hit: HitForm, val spent: Boolean, val jobs: JobsForm)

/**
 * 从全到少的几步：先省花费，再把「缓存命中」缩成「缓存」，再省缓存，再省累计；后台任务的入口比累计、花费、缓存重要（帮手五十三定的先后），
 * 它们都省了还放不下才缩成图标加个数，不整个省掉（有东西在后台跑，这一行上总要看得见、点得着）。圆环和卡住的字（正在压缩、超出窗口、
 * 压缩失败、正在载入）不在这里：一直留着，最后一步还放不下时界面上把卡住的字从末尾截短。
 */
internal val USAGE_STEPS = listOf(
    UsageStep(total = true, hit = HitForm.FULL, spent = true, jobs = JobsForm.FULL),
    UsageStep(total = true, hit = HitForm.FULL, spent = false, jobs = JobsForm.FULL),
    UsageStep(total = true, hit = HitForm.SHORT, spent = false, jobs = JobsForm.FULL),
    UsageStep(total = true, hit = HitForm.NONE, spent = false, jobs = JobsForm.FULL),
    UsageStep(total = false, hit = HitForm.NONE, spent = false, jobs = JobsForm.FULL),
    UsageStep(total = false, hit = HitForm.NONE, spent = false, jobs = JobsForm.SHORT),
)

/** 那一行能写的几格（已经是界面上的字，例如「累计 8.9k」「缓存命中 61%」「缓存 61%」「$0.0008」）；没有的是 null。 */
internal data class UsageTexts(val total: String?, val hitFull: String?, val hitShort: String?, val spent: String?) {
    /** 这一步写哪几格，照先后（累计、缓存、花费）。 */
    fun cells(step: UsageStep): List<String> = listOfNotNull(
        total?.takeIf { step.total },
        when (step.hit) {
            HitForm.FULL -> hitFull
            HitForm.SHORT -> hitShort ?: hitFull
            HitForm.NONE -> null
        },
        spent?.takeIf { step.spent },
    )
}

/** 排好的那一行：写哪几格、后台任务的入口写成什么。 */
internal data class UsageRow(val cells: List<String>, val jobs: JobsForm)

/**
 * 照 [USAGE_STEPS] 挑头一个放得下的。[width] 量一种排法整行要多宽（圆环、卡住的字、各格之间的「 · 」、入口、内边距都算在里面，和 [room]
 * 同一种单位）；[hasJobs] 是有没有后台任务的入口。哪一步都放不下时用最后一步（圆环、卡住的字、缩短的入口；卡住的字界面上从末尾截）。
 */
internal fun usageRow(texts: UsageTexts, hasJobs: Boolean, room: Int, width: (cells: List<String>, jobs: JobsForm) -> Int): UsageRow {
    fun at(step: UsageStep) = UsageRow(texts.cells(step), if (hasJobs) step.jobs else JobsForm.NONE)
    return USAGE_STEPS.map(::at).firstOrNull { width(it.cells, it.jobs) <= room } ?: at(USAGE_STEPS.last())
}

/**
 * 圆环、那串字、后台任务的入口这一个整体（宽 [width]）在这一行里从哪儿起（docs/02 第二十节，项目主人 2026-12-05：「后台命令的那个组件
 * 显示也应该是和前面的东西算作一个整体，居中对齐」）：照整行的宽 [room] 居中；放不下时左边不小于 [start]、右边不越过 [room] - [end]，
 * 前面 [usageRow] 已经照先后缩短过了。入口出现、消失时 [width] 跟着它一帧一帧地变，整体跟着平滑地重新居中。
 */
internal fun usageRowX(room: Int, width: Int, start: Int, end: Int): Int =
    maxOf(start, minOf((room - width) / 2, room - end - width))
