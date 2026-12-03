package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.CompactionStatus
import io.github.miyu_agent.litemiyu.acp.ContentBlock
import io.github.miyu_agent.litemiyu.acp.SessionUpdate
import io.github.miyu_agent.litemiyu.acp.turnOf

/** 一条 session/update 并进消息列表；改的是会话本身（用量、配置项、标题）的，交回怎么改它。 */
internal object Updates {
    /** 算不算这一轮的输出（回答的字、思考、工具调用）：[Chat.turnOutput]。 */
    fun isOutput(u: SessionUpdate): Boolean = u is SessionUpdate.AgentMessageChunk || u is SessionUpdate.AgentThoughtChunk ||
        u is SessionUpdate.ToolCall || u is SessionUpdate.ToolCallUpdate

    fun apply(u: SessionUpdate, t: Transcript, clock: () -> Long): ((OpenSession) -> OpenSession)? {
        when (u) {
            is SessionUpdate.AgentMessageChunk -> (u.content as? ContentBlock.Text)?.let { t.messageChunk(it.text) }
            is SessionUpdate.AgentThoughtChunk -> (u.content as? ContentBlock.Text)?.let { t.thoughtChunk(it.text) }
            is SessionUpdate.UserMessageChunk -> replayedUser(u.content, t, turnOf(u.raw))
            is SessionUpdate.ToolCall -> t.toolCall(Steps.fromCall(u, clock()))
            // 准备了、没变成正式一步的（这一次请求要重试、被停下）：去掉那一行（终端也不留）
            is SessionUpdate.ToolCallUpdate -> if (Steps.discarded(u)) t.discardStep(u.toolCallId) else
                t.toolUpdate(u.toolCallId, { Steps.apply(it, u, clock()) }, { Steps.fromUpdate(u, clock()) })
            is SessionUpdate.Notice -> t.notice(listOfNotNull(u.title, u.description).joinToString("\n"))
            is SessionUpdate.UsageUpdate -> {
                u.meta?.turn?.let(t::turnUsage)
                val session = u.meta?.session
                return { it.copy(usage = Usage(u.used, u.size, u.cost), sessionUsage = session ?: it.sessionUsage) }
            }
            is SessionUpdate.CompactionUpdate ->
                return { it.copy(compacting = u.status == CompactionStatus.IN_PROGRESS) }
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

    /**
     * 载入旧会话时重放的用户的话（docs/01「载入旧会话时用户发过的图和文件」）：字；存成了文件的图是 `resource_link`（`mimeType`
     * 是 `image/…`，没有 `size` 的是文件已经不在了）；别的 `mimeType` 的是文件；没有文件的图（应急模式贴的）是带数据的图片块。
     * 同一句话分成几块来的，[Transcript.userMessage] 并成一个气泡。
     */
    private fun replayedUser(c: ContentBlock, t: Transcript, turn: Long?) {
        when (c) {
            is ContentBlock.Text -> t.userMessage(c.text, coreTurn = turn)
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
            is ContentBlock.Resource, is ContentBlock.Unknown -> Unit
        }
    }
}
