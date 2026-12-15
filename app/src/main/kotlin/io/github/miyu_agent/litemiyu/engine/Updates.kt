package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.CompactionStatus
import io.github.miyu_agent.litemiyu.acp.ContentBlock
import io.github.miyu_agent.litemiyu.acp.SessionUpdate
import io.github.miyu_agent.litemiyu.acp.ReplayTimes
import io.github.miyu_agent.litemiyu.acp.compactionMetaOf
import io.github.miyu_agent.litemiyu.acp.replayTimesOf
import io.github.miyu_agent.litemiyu.acp.RanTimes
import io.github.miyu_agent.litemiyu.acp.ranTimesOf
import io.github.miyu_agent.litemiyu.acp.replayedWokeOf
import io.github.miyu_agent.litemiyu.acp.slashResultOf
import io.github.miyu_agent.litemiyu.acp.turnOf

/** 一条 session/update 并进消息列表；改的是会话本身（用量、配置项、标题）的，交回怎么改它。 */
internal object Updates {
    private const val LOOP = "loop"
    private const val LOOP_STARTED = "started"
    private const val LOOP_CLOSED = "closed"

    /** 算不算这一轮的输出（回答的字、思考、工具调用）：[Chat.turnOutput]。 */
    fun isOutput(u: SessionUpdate): Boolean = u is SessionUpdate.AgentMessageChunk || u is SessionUpdate.AgentThoughtChunk ||
        u is SessionUpdate.ToolCall || u is SessionUpdate.ToolCallUpdate

    /**
     * [marks] 是核心重放时给回报打标记（握手的 `replayMarks`，docs/01 第十二节）；旧的核心没有，回报的原文照 [WokeLines.isRawReport] 认。
     */
    fun apply(u: SessionUpdate, t: Transcript, marks: Boolean = true, say: (String) -> Unit = {}, clock: () -> Long): ((OpenSession) -> OpenSession)? {
        when (u) {
            is SessionUpdate.AgentMessageChunk -> {
                val notice = slashResultOf(u.raw)
                // `/loop` 的回执（docs/01 第二十节）：终端弹一下提示（[say]），不进正文；上次关掉时停了的那一句画成系统说明（重放里有它）
                if (notice?.command == LOOP) {
                    val text = (u.content as? ContentBlock.Text)?.text?.trim().orEmpty()
                    if (notice.result == LOOP_CLOSED) t.compactionNote(NoticeKind.INFO, text) else {
                        t.loopReceipt(notice.result == LOOP_STARTED)
                        if (text.isNotEmpty()) say(text)
                    }
                    return null
                }
                (u.content as? ContentBlock.Text)?.let { t.messageChunk(it.text, notice) }
                // `/compact` 的结果到了：进度那一行换成结果那一行（同一刻，不先空一下）
                if (notice != null) return { it.copy(compacting = null) }
            }
            // 载入的历史带着时刻的（docs/01 第七节）：步骤照样写用时（终端重开会话一样）
            is SessionUpdate.AgentThoughtChunk -> (u.content as? ContentBlock.Text)?.let { t.thoughtChunk(it.text, replayTimesOf(u.raw)) }
            // 重放的回报（后台命令做完、子代理交回报告、上次退出时已停止……）：照现场叫醒的一轮画，不画成你的话
            is SessionUpdate.UserMessageChunk -> {
                val woke = replayedWokeOf(u.raw)
                val text = (u.content as? ContentBlock.Text)?.text
                when {
                    woke != null -> t.replayedWoke(woke)
                    !marks && text != null && WokeLines.isRawReport(text) -> t.replayedRawReport()
                    else -> replayedUser(u.content, t, turnOf(u.raw))
                }
            }
            is SessionUpdate.ToolCall -> {
                val at = replayTimesOf(u.raw)?.startedAt
                t.toolCall(Steps.fromCall(u, at ?: clock()), timed = at != null)
            }
            // 准备了、没变成正式一步的（这一次请求要重试、被停下）：去掉那一行（终端也不留）
            is SessionUpdate.ToolCallUpdate -> if (Steps.discarded(u)) t.discardStep(u.toolCallId) else {
                val times = replayTimesOf(u.raw)
                val ran = ranTimesOf(u.raw)
                val now = times?.endedAt ?: clock()
                t.toolUpdate(u.toolCallId, { Steps.apply(it, u, now).timedBy(times).ranBy(ran) }, { Steps.fromUpdate(u, times?.startedAt ?: now).timedBy(times).ranBy(ran) })
            }
            is SessionUpdate.Notice -> t.notice(listOfNotNull(u.title, u.description).joinToString("\n"))
            is SessionUpdate.UsageUpdate -> {
                u.meta?.turn?.let(t::turnUsage)
                val session = u.meta?.session
                return { it.copy(usage = Usage(u.used, u.size, u.cost), sessionUsage = session ?: it.sessionUsage) }
            }
            is SessionUpdate.CompactionUpdate -> return compaction(u, t)
            is SessionUpdate.ConfigOptionUpdate -> return { it.copy(options = u.configOptions) }
            // 改了名（核心 AD-40）：去掉了的先空着，界面写「未命名会话」，随后照 session/list 换成第一句话（[Engine.refreshTitle]）
            is SessionUpdate.SessionInfoUpdate -> return { s -> if (u.titleCleared) s.copy(title = null) else u.title?.let { s.copy(title = it) } ?: s }
            // 斜杠命令的列表：输入框打「/」时列出来（docs/02 第八节第 7 条）
            is SessionUpdate.AvailableCommandsUpdate -> return { it.copy(commands = u.commands) }
            // 执行计划（核心不发）、认不得的：对话页用不上。
            is SessionUpdate.Plan, is SessionUpdate.Unknown -> Unit
        }
        return null
    }

    /** 重放的这一步带着开始的时刻：照它算用时（[Step.timed]）。 */
    private fun Step.timedBy(times: ReplayTimes?): Step = times?.startedAt?.let { copy(startedAt = it, timed = true) } ?: this

    /** 做完的这一步带着真跑的起止（现场、重放都带）：用时照它（同现场，不算模型写参数的那一截）。 */
    private fun Step.ranBy(ran: RanTimes?): Step = ran?.let { copy(startedAt = it.at, endedAt = it.at + it.ms, timed = true) } ?: this

    /**
     * 压缩的进度（docs/01 第八节）：开始了画进度那一行；自动压缩的结果画一行（压完了、没成），和进度那一行的消失是同一刻；`/compact` 的
     * 结果照它那一段带标记的回答画（[Transcript.messageChunk]），进度那一行留到那时（停下的这一轮结束时收掉）。
     */
    private fun compaction(u: SessionUpdate.CompactionUpdate, t: Transcript): (OpenSession) -> OpenSession {
        val m = compactionMetaOf(u.raw)
        when (u.status) {
            CompactionStatus.IN_PROGRESS -> return { it.copy(compacting = Compacting(m.manual)) }
            CompactionStatus.COMPLETED -> if (!m.manual) t.compactionNote(NoticeKind.COMPACTED, before = m.before, after = m.after)
            CompactionStatus.FAILED -> if (!m.manual) t.compactionNote(NoticeKind.COMPACT_FAILED, u.error.orEmpty())
        }
        return { if (m.manual && u.status != CompactionStatus.CANCELLED) it else it.copy(compacting = null) }
    }

    /**
     * 载入旧会话时重放的用户的话（docs/01「载入旧会话时用户发过的图和文件」）：字；存成了文件的图是 `resource_link`（`mimeType`
     * 是 `image/…`，没有 `size` 的是文件已经不在了）；别的 `mimeType` 的是文件；没有文件的图（应急模式贴的）是带数据的图片块。
     * 同一句话分成几块来的，[Transcript.userMessage] 并成一个气泡。
     */
    private fun replayedUser(c: ContentBlock, t: Transcript, turn: Long?) {
        when (c) {
            is ContentBlock.Text -> {
                // 拼进字里的文件拆回文件的小条（[SaidFiles]），和发的时候一样
                val (said, files) = SaidFiles.split(c.text, ATTACH_FOLDER) { p -> java.io.File(p).let { f -> if (f.isFile) f.length() else -1L } }
                t.userMessage(said, files = files, coreTurn = turn)
            }
            is ContentBlock.Image -> t.userMessage("", inline = listOf(ToolPicture(c.data, c.mimeType)), coreTurn = turn)
            is ContentBlock.ResourceLink -> {
                val path = FileUris.path(c.uri)
                when {
                    c.mimeType?.startsWith("image/") != true ->
                        t.userMessage("", files = listOf(SentFile(c.name, path ?: c.uri, c.size ?: -1)), coreTurn = turn)
                    path == null || c.size == null -> t.userMessage("", missing = 1, coreTurn = turn)
                    else -> t.userMessage("", pictures = listOf(path), coreTurn = turn)
                }
            }
            is ContentBlock.Resource, is ContentBlock.Unknown, is ContentBlock.ImageFile -> Unit
        }
    }
}
