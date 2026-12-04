package io.github.miyu_agent.litemiyu.engine

/**
 * 输入框空着时的小提示（docs/02 第八节第 6 条）。哪几条进候选照这台手机上真有的功能（[available]），挑哪一条照 LiteMiyu 终端
 * `lm2-ui/src/tips.rs`（[TipPicker]）。界面只把 [Tip] 换成资源里的字。
 */
enum class Tip {
    /** AI 回答时可以继续发消息，会自动排队。 */
    QUEUE,

    /** 点「＋」添加图片和文件。 */
    ATTACH,

    /** 点模型名可以换模型（输入框第二行中间）。 */
    MODEL,

    /** 点时间线可以展开每一步。 */
    TIMELINE,

    /** 长按消息可以复制。 */
    COPY,

    /** 从左边缘向右滑打开会话列表。 */
    DRAWER,

    /** 点输入框下面的用量查看明细（右侧边栏）。 */
    USAGE,

    /** / 打开命令列表。 */
    COMMANDS,

    /** /undo 撤回上一轮，/restore 恢复。 */
    UNDO,
}

/**
 * 决定哪几条提示能显示的事实：[attach] 输入框左边有「＋」；[model] 输入框第二行的模型能点（核心给了模型这一项）；[usage] 输入框下面那一行
 * 写着用量（圆环、累计、花费有一样）；[drawerSwipe] 在对话区里向右滑能打开抽屉；[commands] 核心报告的可用命令的名字（不带「/」）。
 */
data class TipFacts(
    val attach: Boolean,
    val model: Boolean,
    val usage: Boolean,
    val drawerSwipe: Boolean,
    val commands: Collection<String>,
)

object Tips {
    /** 这时候能显示的几条，次序固定（[TipPicker] 按下标挑）。 */
    fun available(f: TipFacts): List<Tip> = buildList {
        add(Tip.QUEUE)
        if (f.attach) add(Tip.ATTACH)
        if (f.model) add(Tip.MODEL)
        add(Tip.TIMELINE)
        add(Tip.COPY)
        if (f.drawerSwipe) add(Tip.DRAWER)
        if (f.usage) add(Tip.USAGE)
        if (f.commands.isNotEmpty()) add(Tip.COMMANDS)
        if ("undo" in f.commands && "restore" in f.commands) add(Tip.UNDO)
    }
}

/**
 * 现在写哪一条（照 `tips.rs` 的 `Tips`）：起头随机挑一条；输入框每次从有字变空换一条，随机挑、不挑刚才那条（只有一条的除外）。
 * 随机数是 xorshift，[seed] 由界面给（测试给固定的）。候选变了（核心报告了命令、圆环出来了）时照新的列表挑：原来那条还在就留着。
 */
class TipPicker(seed: Long) {
    private var state = seed or 1L
    private var wasEmpty = true

    /** 现在写的那一条；候选是空的时是 null。 */
    var current: Tip? = null
        private set

    /** 看一眼输入框空不空、候选是哪几条；交回现在写的那一条。 */
    fun see(empty: Boolean, tips: List<Tip>): Tip? {
        val now = current
        current = when {
            tips.isEmpty() -> null
            now == null || now !in tips -> tips[pick(tips.size)]
            empty && !wasEmpty && tips.size > 1 -> {
                val at = tips.indexOf(now)
                tips[(at + 1 + pick(tips.size - 1)) % tips.size]
            }
            else -> now
        }
        wasEmpty = empty
        return current
    }

    private fun pick(n: Int): Int = ((next() ushr 1) % n).toInt()

    /** xorshift：够用，不为这个引随机数库。 */
    private fun next(): Long {
        state = state xor (state shl 13)
        state = state xor (state ushr 7)
        state = state xor (state shl 17)
        return state
    }
}
