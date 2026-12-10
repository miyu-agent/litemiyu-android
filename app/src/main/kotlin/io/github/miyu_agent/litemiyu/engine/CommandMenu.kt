package io.github.miyu_agent.litemiyu.engine


/**
 * 输入框上面的命令列表（docs/02 第八节第 7 条，照 miyu-web 的命令列表）：输入框里的字以「/」开头时列出命令（核心报的和应用自己办的
 * 合在一张表里，[SlashCommands.merge]），接着打字就筛。这里只管列出来和填进输入框；回车时怎么办见 [SlashCommands.read]。
 */
object CommandMenu {
    /**
     * 输入框里是 [text] 时要列出的命令；不该弹出来时是 null：不以「/」开头、打了空白（在写参数了）、一条都对不上、
     * 正好打全了一条的名字且只对得上它（点了一条不带参数的以后列表收起，可以直接发）。
     * 次序照终端 `commands.rs` 的 `filter`：名字（或者别名）以打的字开头的在前，照表里的次序；别的模糊对得上的（[Fuzzy]，名字和别名）
     * 排在后面，越像越前（原来是名字里整串含着的才列）。不分大小写。
     */
    fun match(text: String, commands: List<MenuCommand>): List<MenuCommand>? {
        if (!text.startsWith("/") || commands.isEmpty()) return null
        val typed = text.substring(1)
        if (typed.any { it.isWhitespace() }) return null
        val (head, rest) = commands.partition { c -> (listOf(c.name) + c.aliases).any { it.startsWith(typed, ignoreCase = true) } }
        val hits = if (typed.isEmpty()) head else head + Fuzzy.rank(typed, rest) { listOf(it.name) + it.aliases }
        if (hits.isEmpty()) return null
        if (hits.size == 1 && hits[0].name == typed) return null
        return hits
    }

    /** 点了 [c] 以后输入框里的字：要带参数的（有参数的提示）后面空一格、光标停在最后等着打；不带参数的只写名字，可以直接发。 */
    fun fill(c: MenuCommand): String = if (c.inputHint != null) "/${c.name} " else "/${c.name}"
}
