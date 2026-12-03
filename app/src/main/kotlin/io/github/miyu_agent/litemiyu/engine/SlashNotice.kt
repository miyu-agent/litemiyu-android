package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.AvailableCommand
import io.github.miyu_agent.litemiyu.acp.SlashResult

/**
 * `/compact`、`/clear` 这一轮（docs/02 第十四节第 1 条，docs/01 第八节）：你说的是核心列出来的一条斜杠命令（`available_commands_update`）
 * 的，不画你的那句话、不画回答和收尾行；结果照核心给的标记（`_meta.litemiyu.notice`）画成一行系统说明。清空成了的那一行对话区顶到最上面
 * （miyu-web `follow.js` 的 `toTop`）。
 */
object SlashNotice {
    /**
     * 你说的就是一条核心列出来的命令（前后的空白不算）；后面跟了字的，只有核心说这条命令收字的才算（`compact` 带输入提示，`clear` 不带：
     * 「/clear 一下这个文件夹」是一句平常的话）。
     */
    fun isCommand(said: String, commands: List<AvailableCommand>): Boolean {
        val t = said.trim()
        if (!t.startsWith("/")) return false
        val name = t.substring(1).split(' ', '\n', '\t').first()
        val cmd = commands.firstOrNull { it.name == name } ?: return false
        return t.length == name.length + 1 || cmd.inputHint != null
    }

    /** 结果画成哪一种。 */
    fun kindOf(r: SlashResult): NoticeKind = when {
        r.cleared -> NoticeKind.CLEARED
        r.compacted && r.before != null && r.after != null -> NoticeKind.COMPACTED
        r.failed -> NoticeKind.FAILED
        else -> NoticeKind.INFO
    }
}
