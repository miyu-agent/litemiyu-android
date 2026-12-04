package io.github.miyu_agent.litemiyu.ui.chat

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf

/**
 * 正文里通到后台面板的口子（docs/02 第十六节）：时间线上放到后台的那一步、叫醒那一行、被打断那一轮的「后台仍有 N 个任务在运行」点了打开面板。
 * [running] 是正在看的会话里在跑的后台任务几个，[lastFooter] 是最新一轮的收尾行（只有它写「后台仍有……」）；[open] 打开面板，定位到任务
 * [job]，或者时间线上那一步 [step] 派出的那个任务。只在这几样变了时换一份（流式时不跟着变，读它的几行不重组）。
 */
@Immutable
class JobsAccess(
    val running: Int,
    val lastFooter: String?,
    /** 状态行的入口写什么（[JobsView.badge]）；没有在跑的是 null（不画）。 */
    val badge: io.github.miyu_agent.litemiyu.engine.JobsView.Badge?,
    val open: (job: String?, step: String?) -> Unit,
)

val LocalJobs = compositionLocalOf<JobsAccess?> { null }
