package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.AvailableCommand

/**
 * 输入框上面的命令列表（docs/02 第八节第 7 条，照 miyu-web 的命令列表）：输入框里的字以「/」开头时列出核心报告的可用命令，
 * 接着打字就筛。命令由核心执行，应用不解释，只管列出来和填进输入框。
 */
object CommandMenu {
    /**
     * 输入框里是 [text] 时要列出的命令；不该弹出来时是 null：不以「/」开头、打了空白（在写参数了）、一条都对不上、
     * 正好打全了一条的名字且只对得上它（点了一条不带参数的以后列表收起，可以直接发）。
     * 次序：名字以打的字开头的在前，名字里含着打的字的在后，各自照核心给的次序；不分大小写。
     */
    fun match(text: String, commands: List<AvailableCommand>): List<AvailableCommand>? {
        if (!text.startsWith("/") || commands.isEmpty()) return null
        val typed = text.substring(1)
        if (typed.any { it.isWhitespace() }) return null
        val head = commands.filter { it.name.startsWith(typed, ignoreCase = true) }
        val inside = commands.filter { !it.name.startsWith(typed, ignoreCase = true) && it.name.contains(typed, ignoreCase = true) }
        val hits = head + inside
        if (hits.isEmpty()) return null
        if (hits.size == 1 && hits[0].name == typed) return null
        return hits
    }

    /** 点了 [c] 以后输入框里的字：要带参数的（核心给了 input）后面空一格、光标停在最后等着打；不带参数的只写名字，可以直接发。 */
    fun fill(c: AvailableCommand): String = if (c.inputHint != null) "/${c.name} " else "/${c.name}"
}
