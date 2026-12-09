package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.SlashResult

// [Transcript] 里的系统说明那几行（文件超过 400 行拆出来的）：核心的提示、`/compact` 和 `/clear` 的结果、自动压缩的结果，
// 和导出用的这一轮已经出了的回答。

/** 核心发来的提示（没接上的 MCP 服务之类）：一行黄字。 */
fun Transcript.notice(text: String) {
    closeLive()
    items.add(ChatItem.Notice("n$turn.${notices++}", text))
}

/**
 * `/compact`、`/clear` 的结果（带 `_meta.litemiyu.notice` 的那一段，docs/01 第八节）：一行系统说明，字照核心给的；不画成 AI 的回答、
 * 不给复制、重做，这一轮不加收尾行（[slashDone]）。
 */
internal fun Transcript.slashResult(text: String, r: SlashResult) {
    closeLive()
    // 发的时候没认出是命令的（会话的命令列表还没到）：这一轮照命令的一轮收尾，你的那句「/compact」不画
    if (slash == null) {
        slash = StringBuilder()
        val u = items.getOrNull(turnStart) as? ChatItem.User
        if (u != null && turnStart == items.size - 1 && u.text.trim().startsWith("/")) items.removeAt(turnStart)
    }
    slashDone = turn
    items.add(ChatItem.Notice("c$turn.${notices++}", text.trim(), SlashNotice.kindOf(r), r.before, r.after))
}

/**
 * 自动压缩的结果（`compaction_update` 的 `completed`、`failed`，`trigger` 是 `auto`）：压完了「● 上下文已压缩：98k → 12k token」，
 * 没成「压缩失败：原因」（终端 `transcript/compaction.rs`）。夹在这一轮里，前后的时间线、回答照常。
 */
fun Transcript.compactionNote(kind: NoticeKind, text: String = "", before: Long? = null, after: Long? = null) {
    closeLive()
    items.add(ChatItem.Notice("n$turn.${notices++}", text, kind, before, after))
}

/** 斜杠命令那一轮没带结果标记的字（旧的核心）、命令出错的原因：一轮结束时照核心的原话画一行（出错的红字，别的暗字）。 */
internal fun Transcript.flushSlash(failed: Boolean = false) {
    val said = slash ?: return
    slash = null
    slashDone = turn
    val text = said.toString().trim()
    if (text.isNotEmpty()) items.add(ChatItem.Notice("c$turn", text, if (failed) NoticeKind.FAILED else NoticeKind.INFO))
}

/** 这一轮还没有脚注时已经出了的回答（导出用，[Export]）；最后一行已经是脚注的是空的。 */
fun Transcript.pendingAnswer(): String {
    if (items.lastOrNull() is ChatItem.Footer) return ""
    val now = answer?.text()?.trim().orEmpty()
    return listOf(turnAnswer.toString(), now).filter { it.isNotBlank() }.joinToString("\n\n")
}

/**
 * `/loop` 的回执到了（docs/01 第二十节第二小节）：开了的（[started]）这一轮照常是你说的话加回答；停的、读不懂的不开一轮，照
 * `/compact` 的办法收成命令的一轮：你的那句话不画（读不懂的发的时候当成开循环画了，这里收掉）、不加收尾行。回执的字由 Engine 弹一下。
 */
internal fun Transcript.loopReceipt(started: Boolean) {
    if (started) return
    closeLive()
    if (slash == null) {
        slash = StringBuilder()
        val u = items.getOrNull(turnStart) as? ChatItem.User
        if (u != null && turnStart == items.size - 1 && LoopWords.isLoop(u.text)) items.removeAt(turnStart)
    }
    slashDone = turn
}

/**
 * 一轮在跑时当场开循环（docs/01 第三十一节）：你敲的 `/loop …` 当场画进正文，接在这一轮已经出的后面（同终端：敲下去当场出现在正文里），
 * 这一轮接下来的输出接在它后面。不另开一轮：这一轮的用时、收尾行、时间线照这一轮开始时的算（[Engine.startLoopNow]）。
 */
internal fun Transcript.typedInTurn(text: String) {
    closeLive()
    items.add(ChatItem.User("u$turn.typed${items.size}", text, 0))
}

/**
 * 往子代理说的、排着的那一句被它这一次请求带上了（核心推来原话，[Engine.heardByAgent]）：画成你说的话。它这一轮还在跑（[inTurn]）的接在这一轮
 * 已经出的后面、不另开一轮（同 [typedInTurn]：它下一次请求带上了，这一轮接着出的接在后面）；不在跑的开它的下一轮。和上一句是同一次带上的
 * （[after] 是上一句的行、中间还没有它的输出）并进那一个气泡，中间空一行（同主会话排着的几句一起发）。交回这一句所在的行。
 */
internal fun Transcript.heard(text: String, after: String?, now: Long, inTurn: Boolean): String {
    val last = items.lastOrNull()
    if (last is ChatItem.User && last.key == after && answer == null && segment == null) {
        items[items.size - 1] = last.copy(text = last.text + "\n\n" + text)
        return last.key
    }
    if (inTurn) closeLive() else newTurn(now)
    val key = "u$turn.heard${items.size}"
    items.add(ChatItem.User(key, text, 0))
    return key
}

/** 最后一行是 [key] 那一句你说的话（后面还没有输出）：拿掉它、交回它的字；不是的交回 null。 */
internal fun Transcript.takeLastSaid(key: String?): String? {
    val last = items.lastOrNull() as? ChatItem.User ?: return null
    if (key == null || last.key != key || answer != null || segment != null) return null
    items.removeAt(items.size - 1)
    return last.text
}
