package io.github.miyu_agent.litemiyu.platform

import android.content.Context
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.linux.TaskPhase
import io.github.miyu_agent.litemiyu.linux.ToolsStage

/** 通知上装 Linux 环境的那一行：「Ubuntu · 正在下载 35%」。字和设置页上的进度用同一套（strings_linux.xml）。 */
object LinuxNotice {
    fun line(context: Context, note: InstallNote): String {
        val stage = context.getString(stageText(note.phase, note.stage))
        // 发行版的名字照定下来的界面语言挑（同通知上别的字，docs/04-多语言.md）
        val head = "${note.name.pick(LanguageTable.words(AppLanguage.current.value))} · $stage"
        return if (note.percent != null && note.phase != TaskPhase.FINISH) "$head ${note.percent}%" else head
    }

    /** 走到哪的叫法（界面上的进度也用它）。 */
    fun stageText(phase: TaskPhase, stage: ToolsStage?): Int = when (phase) {
        TaskPhase.WAITING -> R.string.linux_stage_waiting
        TaskPhase.DOWNLOAD -> R.string.linux_stage_download
        TaskPhase.UNPACK -> R.string.linux_stage_unpack
        TaskPhase.FINISH -> R.string.linux_stage_finish
        TaskPhase.TOOLS -> when (stage) {
            ToolsStage.DOWNLOAD -> R.string.linux_stage_tools_download
            ToolsStage.INSTALL -> R.string.linux_stage_tools_install
            ToolsStage.INDEX, null -> R.string.linux_stage_tools_index
        }
        TaskPhase.DONE -> R.string.linux_stage_done
        TaskPhase.FAILED -> R.string.linux_stage_failed
    }
}
