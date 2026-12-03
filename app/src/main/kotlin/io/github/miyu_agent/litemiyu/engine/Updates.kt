package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.CompactionStatus
import io.github.miyu_agent.litemiyu.acp.ContentBlock
import io.github.miyu_agent.litemiyu.acp.SessionUpdate

/** 一条 session/update 并进消息列表；改的是会话本身（用量、配置项、标题）的，交回怎么改它。 */
internal object Updates {
    fun apply(u: SessionUpdate, t: Transcript, clock: () -> Long): ((OpenSession) -> OpenSession)? {
        when (u) {
            is SessionUpdate.AgentMessageChunk -> (u.content as? ContentBlock.Text)?.let { t.messageChunk(it.text) }
            is SessionUpdate.AgentThoughtChunk -> (u.content as? ContentBlock.Text)?.let { t.thoughtChunk(it.text) }
            is SessionUpdate.UserMessageChunk -> when (val c = u.content) {
                is ContentBlock.Text -> t.userMessage(c.text)
                is ContentBlock.Image -> t.userMessage("", images = 1)
                is ContentBlock.ResourceLink -> t.userMessage(c.uri)
                else -> Unit
            }
            is SessionUpdate.ToolCall -> t.toolCall(Steps.fromCall(u, clock()))
            is SessionUpdate.ToolCallUpdate ->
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
            is SessionUpdate.SessionInfoUpdate -> return { s -> u.title?.let { s.copy(title = it) } ?: s }
            // 斜杠命令的列表：输入框打「/」时列出来（docs/02 第八节第 7 条）
            is SessionUpdate.AvailableCommandsUpdate -> return { it.copy(commands = u.commands) }
            // 执行计划（核心不发）、认不得的：对话页用不上。
            is SessionUpdate.Plan, is SessionUpdate.Unknown -> Unit
        }
        return null
    }
}
