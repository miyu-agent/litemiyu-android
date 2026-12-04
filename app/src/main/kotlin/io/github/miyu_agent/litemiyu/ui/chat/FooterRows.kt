package io.github.miyu_agent.litemiyu.ui.chat

/*
 * 一轮下面那一行怎么排（docs/02 第八节第 8 条；项目主人 2026-12-03 晚看真机：「输出末尾的换行逻辑不对」）。
 * 这里不碰界面：给定各格的字、量字宽的办法、整行的宽度和复制按钮的宽度，交回每一行的字和模型用了哪种写法。
 */

/**
 * 收尾行的几格：核心写的「13.9k(C68%)」（终端 `done_row` 的 token 和缓存命中率）拆成两格「13.9k」和带文字的「缓存命中 68%」，和输入框
 * 下面那一行同一个写法（docs/02 第二十节，项目主人 2026-12-04）。[hitAt] 是缓存那一格在第几格（没有的是 -1），[short] 是它缩短的写法
 * 「缓存 68%」。
 */
internal data class FooterCells(val parts: List<String>, val hitAt: Int = -1, val short: String? = null)

/** 照核心给的几段拆出缓存那一格（[full]、[short] 把命中率写成「缓存命中 68%」「缓存 68%」）；别的段原样。 */
internal fun footerCells(parts: List<String>, full: (String) -> String, short: (String) -> String): FooterCells {
    val out = ArrayList<String>(parts.size + 1)
    var at = -1
    var narrow: String? = null
    for (p in parts) {
        val t = io.github.miyu_agent.litemiyu.engine.TokensHit.parse(p)
        if (at < 0 && t != null && !t.sum && t.hit != null) {
            out += t.tokens
            at = out.size
            out += full(t.hit)
            narrow = short(t.hit)
        } else {
            out += p
        }
    }
    return FooterCells(out, at, narrow)
}

/**
 * 照 [footerRows] 排；缓存那一格缩成「缓存 68%」能少折一行时用缩短的（项目主人 2026-12-04：「放不下缩成『缓存 61%』」）。别的格子照旧不缩写，
 * 折行的规矩不变（只在「 · 」处折、给按钮留宽度）。
 */
internal fun footerRowsHit(cells: FooterCells, model: Int, room: Int, button: Int, measure: (String) -> Int, beside: Int = 1): FooterRows {
    val full = footerRows(cells.parts, model, room, button, measure, beside)
    val short = cells.short ?: return full
    if (cells.hitAt !in cells.parts.indices) return full
    val narrow = footerRows(cells.parts.toMutableList().also { it[cells.hitAt] = short }, model, room, button, measure, beside)
    return if (narrow.lines.size < full.lines.size) narrow else full
}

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
 * - **按钮只和最后几行并排**：别的行用整行的宽度 [room]；按钮那一排（触摸的范围比一行字高，竖着盖住最后 [beside] 行，[besideRows]）
 *   盖住的几行都要给它留出 [button]（按钮量出来的宽度加上和字之间的间距）；放不下时那一行的最后一格折到下一行，按钮跟着最后一行
 *   （h62：原来只给最后一行留，按钮的触摸范围竖着盖到上一行，上一行的字伸到按钮底下）。
 *
 * [measure] 量一段字有多宽（和 [room]、[button] 同一种单位）。
 */
internal fun footerRows(parts: List<String>, model: Int, room: Int, button: Int, measure: (String) -> Int, beside: Int = 1): FooterRows {
    if (parts.isEmpty()) return FooterRows(emptyList(), null)
    val near = if (button > 0) beside.coerceAtLeast(1) else 0
    if (model !in parts.indices) return FooterRows(render(pack(parts, room, button, near, measure), parts, room, button, near, measure), null)
    val forms = ModelForm.entries.filter { it != ModelForm.SHORT || shortModel(parts[model]) != parts[model] }
    fun with(form: ModelForm) = parts.toMutableList().also { it[model] = modelText(parts[model], form) }
    for (form in forms) {
        val cells = with(form)
        val rows = pack(cells, room, button, near, measure)
        if (model == 0 || model in rows[0]) return FooterRows(render(rows, cells, room, button, near, measure), form)
    }
    // 连最后一段都接不进第一行：模型自己占一行，用放得下的最全的写法
    val alone = forms.firstOrNull { measure(WRAP_LEAD + modelText(parts[model], it)) <= room } ?: ModelForm.BARE
    val cells = with(alone)
    return FooterRows(render(pack(cells, room, button, near, measure), cells, room, button, near, measure), alone)
}

/**
 * 按钮那一排竖着盖住最后几行：它高 [box]、中线对着最后一行的中线，一行高 [line]（同一种单位）。盖到上面一行的一点点也算（字和按钮的触摸
 * 范围不叠）。没有按钮（[box] ≤ 0）是 0。
 */
internal fun besideRows(line: Int, box: Int): Int {
    if (box <= 0) return 0
    if (line <= 0) return 1
    val above = (box - line + 1) / 2
    return 1 + if (above <= 0) 0 else (above + line - 1) / line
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

/**
 * 贪心地排（[room]），再给按钮让地方：最后 [near] 行里有连按钮放不下、又不止一格的，把它的最后一格挪到下一行（下一行没有了就新起一行），
 * 挪完再看（行多了，「最后几行」跟着变），直到最后 [near] 行都放得下或者只剩一格。交回每一行放哪几格。
 */
private fun pack(cells: List<String>, room: Int, button: Int, near: Int, measure: (String) -> Int): List<List<Int>> {
    val rows = mutableListOf(mutableListOf(0))
    for (k in 1 until cells.size) {
        val row = rows.last()
        if (measure(lineText(row + k, cells)) > room) rows += mutableListOf(k) else row += k
    }
    while (true) {
        val i = (maxOf(0, rows.size - near) until rows.size).firstOrNull { rows[it].size >= 2 && measure(lineText(rows[it], cells)) > room - button } ?: break
        val moved = rows[i].removeAt(rows[i].size - 1)
        if (i + 1 < rows.size) rows[i + 1].add(0, moved) else rows += mutableListOf(moved)
    }
    return rows
}

/** 每一行的字；一格比可用的宽度还宽时从末尾截（按钮盖住的最后 [near] 行可用的要减掉按钮）。 */
private fun render(rows: List<List<Int>>, cells: List<String>, room: Int, button: Int, near: Int, measure: (String) -> Int): List<String> =
    rows.mapIndexed { i, row ->
        val limit = if (i >= rows.size - near) (room - button).coerceAtLeast(1) else room
        clipEnd(lineText(row, cells), limit, measure)
    }
