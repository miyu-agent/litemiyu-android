package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.ReplayedWoke
import io.github.miyu_agent.litemiyu.acp.WokeCause

/**
 * 叫醒那一轮打头的那几行（「● 后台命令完成 · 睡三秒 · 3s」）从核心给的 `causes` 里取字和任务编号：现场的
 * `_litemiyu/session/woke`（[Engine.woke]）和载入旧会话时重放的回报（[Transcript.replayedWoke]）都从这里取，画成同一个样子。
 */
internal object WokeLines {
    /** 每一条回报一行：核心写好的 `line`（没有的照标题）。 */
    fun lines(causes: List<WokeCause>): List<String> = causes.map { it.line.ifEmpty { it.title } }

    /** 每一行说的是哪个任务（点了打开后台面板、定位到它）。别的会话来的那几行、到点的那一行（循环不在后台面板里）没有。 */
    fun jobs(causes: List<WokeCause>): List<String?> = causes.map { if (it.kind in PEER_KINDS || it.kind == TIMER) null else it.job }

    /**
     * 到点交进来的那一行（`kind: timer`，docs/01 第二十节第三小节）的全文：终端「这句话太长时只显示开头，点击这一行可以看全文」
     * （`user_rows.rs` 照 `foreign_rows` 画）。全文是那一行打头的「循环 · 」加上交的原话（原话里的换行留着）；光打 `/loop` 开的
     * （那一行写「由 AI 自己决定」，交的是出厂的英文）不给看、不能点，同终端。别的起因是 null。
     */
    fun fulls(causes: List<WokeCause>): List<String?> = causes.map { c ->
        if (c.kind != TIMER || c.title.isEmpty()) return@map null
        val flat = c.title.replace('\n', ' ')
        if (!c.line.endsWith(flat)) null else c.line.removeSuffix(flat) + c.title
    }

    private const val TIMER = "timer"

    /** 每一行说的是哪个会话（别的会话发来的话、它空了：点了切过去，docs/02 第二十二节）。 */
    fun sessions(causes: List<WokeCause>): List<String?> = causes.map { if (it.kind in PEER_KINDS) it.session else null }

    private val PEER_KINDS = setOf("session", "idle")

    /**
     * 旧的核心（握手没有 `replayMarks`）重放时，回报是一条「你说的话」，字是交给模型的原文（`<command-ended job=… reason=…>`
     * 这样的标签包着）。认出它是回报，好不画成你的气泡、不摆原文；只认开头的标签名，不从里面拆字（字由核心给，旧核心没给）。
     * 标签名照核心 `resources/core/jobs/` 里那几个 `…-open.txt`（3da0d17 以前的几版都一样）。
     */
    fun isRawReport(text: String): Boolean {
        val t = text.trimStart()
        return RAW_TAGS.any { t.startsWith(it) }
    }

    private val RAW_TAGS = listOf("<command-ended ", "<subagent-report ", "<subagent-message ", "<command-lines ")
}

/**
 * 载入旧会话时重放的回报（docs/01 第十二节）：一轮结束以后才落的，照现场 started 另开一轮，打头那几行同现场；落在一轮进行中的
 * （[ReplayedWoke.inTurn]），现场只有后台任务列表的通知、正文里什么都不画，重放时也不画、不另开一轮（同现场）。
 */
internal fun Transcript.replayedWoke(woke: ReplayedWoke) {
    if (woke.inTurn || woke.causes.isEmpty()) return
    wokeTurn(WokeLines.lines(woke.causes), WokeLines.jobs(woke.causes), live = false, sessions = WokeLines.sessions(woke.causes), fulls = WokeLines.fulls(woke.causes))
}

/**
 * 旧的核心重放的回报原文（[WokeLines.isRawReport]）：同样另开一轮，打头一行暗色的「后台任务的回报」（[ChatItem.Woke] 的
 * `lines` 是空的，界面写这一句），不摆原文、不给编辑和复制。连着的几条（中间没有回答、步骤）只画一行，同现场一次叫醒带上几条。
 */
internal fun Transcript.replayedRawReport() {
    val last = items.lastOrNull()
    if (last is ChatItem.Woke && last.lines.isEmpty() && answer == null && segment == null) return
    wokeTurn(emptyList(), live = false)
}
