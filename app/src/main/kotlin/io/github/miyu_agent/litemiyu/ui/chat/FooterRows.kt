package io.github.miyu_agent.litemiyu.ui.chat

/*
 * 一轮下面那一行怎么排（docs/02 第八节第 8 条；项目主人 2026-12-03 晚看真机：「输出末尾的换行逻辑不对」）。
 * 这里不碰界面：给定各格的字、量字宽的办法、整行的宽度和复制按钮的宽度，交回每一行的字和模型用了哪种写法。
 */

/** 排好的一轮下面那一行：每一行的字（第一行不带打头的字，折下来的以「· 」打头），[form] 是模型那一格用的写法（没有模型那一格时是空）。 */
internal data class FooterRows(val lines: List<String>, val form: ModelForm?)

/**
 * 照终端 `done_row.rs` 的 `pieces` 贪心地往一行里放格子，只在「 · 」处折行，折下来的那一行以「· 」打头；一格比一行还宽时才从末尾截掉加 `…`。
 * 在它上面加两条（项目主人 2026-12-03 晚）：
 *
 * - **第一行不只有时刻**：模型那一格（第 [model] 格，没有时传 -1）接不进第一行时，先照状态行的规矩（终端 `footer.rs`）把它缩短再排：
 *   模型编号只写最后一段（`magpie/opencode-go/deepseek-v4.1-flash` → `magpie/deepseek-v4.1-flash`），还放不下只写最后一段
 *   （`deepseek-v4.1-flash`）。连最后一段都接不进第一行时，模型自己占一行，用这一行放得下的最全的写法，都放不下从末尾截。
 *   别的格子（用时、用量、速度）不缩写。
 * - **复制按钮只和最后一行并排**：别的行用整行的宽度 [room]；最后一行要给按钮留出 [button]，连按钮放不下时最后一格折到下一行，按钮跟着它。
 *
 * [measure] 量一段字有多宽（和 [room]、[button] 同一种单位）。
 */
internal fun footerRows(parts: List<String>, model: Int, room: Int, button: Int, measure: (String) -> Int): FooterRows {
    if (parts.isEmpty()) return FooterRows(emptyList(), null)
    if (model !in parts.indices) return FooterRows(render(pack(parts, room, button, measure), parts, room, button, measure), null)
    val forms = ModelForm.entries.filter { it != ModelForm.SHORT || shortModel(parts[model]) != parts[model] }
    fun with(form: ModelForm) = parts.toMutableList().also { it[model] = modelText(parts[model], form) }
    for (form in forms) {
        val cells = with(form)
        val rows = pack(cells, room, button, measure)
        if (model == 0 || model in rows[0]) return FooterRows(render(rows, cells, room, button, measure), form)
    }
    // 连最后一段都接不进第一行：模型自己占一行，用放得下的最全的写法
    val alone = forms.firstOrNull { measure(WRAP_LEAD + modelText(parts[model], it)) <= room } ?: ModelForm.BARE
    val cells = with(alone)
    return FooterRows(render(pack(cells, room, button, measure), cells, room, button, measure), alone)
}

/** 模型那一格在这一种写法下写成什么：[ModelForm.FULL] 照核心给的；SHORT 只留第一段（供应商）和最后一段；BARE 只写最后一段。 */
internal fun modelText(cell: String, form: ModelForm): String = when (form) {
    ModelForm.FULL -> cell
    ModelForm.SHORT -> shortModel(cell)
    ModelForm.BARE -> cell.substringAfterLast('/')
}

private fun shortModel(cell: String): String {
    val first = cell.substringBefore('/')
    val last = cell.substringAfterLast('/')
    return if (cell.count { it == '/' } < 2) cell else "$first/$last"
}

/** 一行的字：第一行（从第 0 格起）不带打头的字，别的以「· 」打头，格子之间「 · 」。 */
private fun lineText(row: List<Int>, cells: List<String>): String =
    (if (row.first() == 0) "" else WRAP_LEAD) + row.joinToString(SEP) { cells[it] }

/** 贪心地排（[room]），再给最后一行的按钮让地方：最后一行连按钮放不下、又不止一格时，把它的最后一格挪到新的一行。交回每一行放哪几格。 */
private fun pack(cells: List<String>, room: Int, button: Int, measure: (String) -> Int): List<List<Int>> {
    val rows = mutableListOf(mutableListOf(0))
    for (k in 1 until cells.size) {
        val row = rows.last()
        if (measure(lineText(row + k, cells)) > room) rows += mutableListOf(k) else row += k
    }
    while (true) {
        val last = rows.last()
        if (last.size < 2 || measure(lineText(last, cells)) <= room - button) break
        rows += mutableListOf(last.removeAt(last.size - 1))
    }
    return rows
}

/** 每一行的字；一格比可用的宽度还宽时从末尾截（最后一行可用的要减掉按钮）。 */
private fun render(rows: List<List<Int>>, cells: List<String>, room: Int, button: Int, measure: (String) -> Int): List<String> =
    rows.mapIndexed { i, row ->
        val limit = if (i == rows.size - 1) (room - button).coerceAtLeast(1) else room
        clipEnd(lineText(row, cells), limit, measure)
    }
