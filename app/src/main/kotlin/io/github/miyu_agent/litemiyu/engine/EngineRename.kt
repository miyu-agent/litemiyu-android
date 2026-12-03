package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.RpcException
import io.github.miyu_agent.litemiyu.acp.UnexpectedResponseException
import io.github.miyu_agent.litemiyu.acp.busy
import io.github.miyu_agent.litemiyu.acp.renameSession
import io.github.miyu_agent.litemiyu.acp.retitleSession
import kotlinx.coroutines.launch

// Engine 里给会话改名的那几个方法（docs/01「五、会话改名」；终端 `/rename`：自己起、`/rename -` 去掉、只打 `/rename` 让 AI 起）。
// 和 Engine.kt 是一个东西，只是分开放；线程的规矩同 Engine：状态只在 scope 的那一条线程上改。
//
// 一轮在跑时核心回「还在忙」：不拦着人（第十四节第二类），记下来，这一轮完了、接着发排着的话以前改（终端「等到空当再改」，
// [Engine.afterTurn]）。让 AI 起名的那一阵核心也算在忙：这期间发的话照撤回时的规矩排着（[OpenSession.reverting]），起完接着发。

/** 怎么改名。 */
sealed interface Retitle {
    /** 改成 [title]（前后的空白核心去掉）。 */
    data class To(val title: String) : Retitle

    /** 去掉标题（会话列表里回到照第一句话写）。 */
    data object Clear : Retitle

    /** 让 AI 照最近几轮对话起一个。 */
    data object Ai : Retitle
}

/** 改名的结果（界面弹一句；字照终端 `rename.*`）。 */
sealed interface RenameNote {
    val sessionId: String

    /** 改好了：[title] 是改成的（去掉了的是 null）。 */
    data class Done(override val sessionId: String, val title: String?) : RenameNote

    /** 这一轮还在跑：记下了，完了再改。 */
    data class Queued(override val sessionId: String) : RenameNote

    /** 让 AI 起名：请求发出去了（起好要几秒）。 */
    data class Working(override val sessionId: String) : RenameNote

    /** 没成：[message] 是核心给人看的话（照 `ui.language`）。 */
    data class Failed(override val sessionId: String, val message: String) : RenameNote
}

/** 给会话 [sessionId] 改名（抽屉里会话的菜单、「这个会话」面板）。核心不带改名的什么都不做（界面不给入口）。 */
fun Engine.rename(sessionId: String, how: Retitle) {
    scope.launch { renameNow(sessionId, how) }
}

/**
 * 改名的那一下。会话不在这条连接上开着的（列表里别的会话、核心重新起过的）先 `session/resume`（不重放），改完关掉、不留在内存里；
 * 在这条连接上开着的直接改。在跑、在撤回、在起名的记下来等空当（[Chat.pendingRename]）。
 */
internal suspend fun Engine.renameNow(sessionId: String, how: Retitle, attempt: Int = 0) {
    val c = client ?: return
    if ((_core.value as? CoreStatus.Ready)?.rename != true) return
    val chat = chatOf(sessionId)
    if (chat != null && (chat.session.running || chat.session.reverting)) {
        chat.pendingRename = how
        renameNotesFlow.tryEmit(RenameNote.Queued(sessionId))
        return
    }
    val held = chat != null && chat.session.status == SessionStatus.Open && !chat.reload
    val known = chats.containsKey(sessionId)
    if (!held) {
        val cwd = chat?.session?.cwd?.ifEmpty { null } ?: _sessions.value.firstOrNull { it.sessionId == sessionId }?.cwd ?: workDir()
        try {
            c.resumeSession(sessionId, cwd)
        } catch (e: Exception) {
            log("session/resume for rename failed: $e")
            renameNotesFlow.tryEmit(RenameNote.Failed(sessionId, e.message ?: e.toString()))
            return
        }
    }
    val ai = how == Retitle.Ai
    if (ai) {
        chat?.let { it.session = it.session.copy(reverting = true); if (it === view) publish() }
        renameNotesFlow.tryEmit(RenameNote.Working(sessionId))
    }
    try {
        val title = when (how) {
            is Retitle.To -> c.renameSession(sessionId, how.title)
            Retitle.Clear -> c.renameSession(sessionId, null)
            Retitle.Ai -> c.retitleSession(sessionId)
        }
        renameNotesFlow.tryEmit(RenameNote.Done(sessionId, title))
    } catch (e: RpcException) {
        // 核心那头在忙：应用这头在跑的等这一轮完了；应用这头已经闲了的（刚停下的一轮核心还在收尾）过一会儿再试，最多试几次，
        // 不在 Queued 上一直等下去（那要等到下一轮完了才改）
        if (e.busy && chat != null && chat.session.running) {
            chat.pendingRename = how
            renameNotesFlow.tryEmit(RenameNote.Queued(sessionId))
        } else if (e.busy && attempt < RENAME_TRIES) {
            scope.launch {
                kotlinx.coroutines.delay(RENAME_WAIT_MS)
                renameNow(sessionId, how, attempt + 1)
            }
        } else {
            log("rename failed: ${e.code} ${e.dataString("reason")}")
            renameNotesFlow.tryEmit(RenameNote.Failed(sessionId, e.message.orEmpty()))
        }
    } catch (e: java.io.IOException) {
        renameNotesFlow.tryEmit(RenameNote.Failed(sessionId, e.message ?: e.javaClass.simpleName))
    } catch (e: UnexpectedResponseException) {
        renameNotesFlow.tryEmit(RenameNote.Failed(sessionId, e.message ?: e.javaClass.simpleName))
    } finally {
        if (ai && chat != null) {
            chat.session = chat.session.copy(reverting = false)
            if (chat === view) publish()
            scope.launch { drain(chat) }
        }
    }
    if (!held) {
        // 只为改名接上的：关掉，改名时到的通知收下的那一份也不留（再看它时照编号载入）
        runCatching { c.closeSession(sessionId) }.onFailure { log("session/close after rename failed: $it") }
        if (!known) chats.remove(sessionId)?.let { if (it !== view) drop(it) }
    }
    markChanged()
    refreshTitle(c)
}

/** 核心说「还在忙」、应用这头已经闲了时隔多久再试、最多试几次（一轮刚停下时核心收尾的那一会儿）。 */
internal const val RENAME_WAIT_MS = 500L
internal const val RENAME_TRIES = 20
