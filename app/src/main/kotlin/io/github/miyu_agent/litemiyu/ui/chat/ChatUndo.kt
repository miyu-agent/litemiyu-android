package io.github.miyu_agent.litemiyu.ui.chat

import android.content.Context
import android.net.Uri
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import io.github.miyu_agent.litemiyu.ui.flash.Flash
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.engine.CoreStatus
import io.github.miyu_agent.litemiyu.engine.ChatItem
import io.github.miyu_agent.litemiyu.engine.Engine
import io.github.miyu_agent.litemiyu.engine.OpenSession
import io.github.miyu_agent.litemiyu.engine.TakenBack
import io.github.miyu_agent.litemiyu.engine.TurnRules
import io.github.miyu_agent.litemiyu.engine.UndoNote
import io.github.miyu_agent.litemiyu.engine.redo
import io.github.miyu_agent.litemiyu.media.Attacher
import java.io.File

/**
 * 这一刻的两排按钮（[TurnActions]）：核心能撤回、这个会话没在跑、没在撤时能编辑、重做。正在编辑一句时（[Editor]）没有「重做」（发出去的是
 * 改过的那一句），点别的一句的「编辑」换成编辑那一句。重做以前记住那一句的位置，重发的落回原处（跟随器的 `keep`）。
 */
@Composable
fun rememberTurnActions(engine: Engine, s: OpenSession, core: CoreStatus, editor: Editor, follower: Follower): TurnActions {
    val undo = (core as? CoreStatus.Ready)?.undo == true
    val enabled = undo && !s.running && !s.reverting && !s.replaying
    val editing = s.editing?.key
    return remember(s.items, undo, enabled, editing, editor, follower) {
        val redo = TurnRules.redoFooter(s.items).takeIf { editing == null }
        val last = s.items.lastOrNull { it is ChatItem.User }?.key
        TurnActions(undo, enabled, TurnRules.editable(s.items), redo, onEdit = editor::start, onRedo = {
            last?.let(follower::keep)
            engine.redo()
        }, editing = editing)
    }
}

/**
 * 撤回以后放回来的话（编辑、撤回上一轮、刚发出去就打断，[Engine.takenBack]）：正在看的会话的放回输入框（框里已经有字的，撤回的放在前面，
 * 同撤回排着的话），图、文件放回附件区，弹出键盘接着打；不在看的会话的放进它的草稿（切过去时放回来）。撤不成的、要说一句的弹一条提示。
 * 撤掉的几轮里 AI 改过文件、跑过命令的，第一次说一句「文件不会被还原」（只说一次，记在应用自己的设置里）。
 */
@Composable
fun TakeBackEffect(
    engine: Engine,
    sessionId: String?,
    input: TextFieldState,
    attacher: Attacher?,
    typeAgain: () -> Unit,
    restoreRow: Boolean,
    onUndoFailed: () -> Unit,
) {
    val context = LocalContext.current
    val current = androidx.compose.runtime.rememberUpdatedState(sessionId)
    LaunchedEffect(engine) {
        engine.takenBack.collect { back ->
            if (back.sessionId == current.value) {
                val now = input.text.toString()
                if (back.text.isNotEmpty()) input.setTextAndPlaceCursorAtEnd(if (now.isBlank()) back.text else "${back.text}\n$now")
                attacher?.addPictures(back.pictures.map { Uri.fromFile(File(it)) })
                attacher?.putBackFiles(back.files)
                typeAgain()
            } else {
                val had = engine.drafts.take(back.sessionId)
                val text = listOf(back.text, had?.text.orEmpty()).filter { it.isNotBlank() }.joinToString("\n")
                engine.drafts.put(back.sessionId, text, had?.attachments.orEmpty())
            }
            // 停了几个任务写在正文底下「已撤回」那一行里的，不再另弹（一个状态只说一遍）
            sayUndone(context, back.lostPictures, R.plurals.undo_pictures_lost, back.filesTouched, if (restoreRow) 0 else back.jobs)
        }
    }
    LaunchedEffect(engine) {
        engine.undoNotes.collect { n ->
            when (n) {
                is UndoNote.Failed -> {
                    onUndoFailed()
                    if (n.message.isNotBlank()) Flash.show(context, n.message, long = true)
                }
                is UndoNote.Redone -> {
                    sayUndone(context, n.lost, R.plurals.redo_pictures_lost, n.filesTouched, n.jobs)
                }
            }
        }
    }
}

/**
 * 撤回、重做以后要说的几样合成一条提示，一样一行（提示是新的替掉旧的，分开弹只看得到最后一句）：有 [lost] 张图没能放回、没有再发；
 * 停了后台任务（miyu-web「已撤回 · 已停止 N 个任务」）；改过文件的第一次说一句文件不会被还原。有图没放回、文件那一句的停得长一点。
 */
private fun sayUndone(context: Context, lost: Int, lostRes: Int, filesTouched: Boolean, jobs: Int) {
    val lines = mutableListOf<String>()
    var long = lost > 0
    if (lost > 0) lines += context.resources.getQuantityString(lostRes, lost, lost)
    if (jobs > 0) lines += context.getString(R.string.undone_jobs, jobs)
    if (filesTouched) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (!prefs.getBoolean(KEY_FILES_NOTED, false)) {
            prefs.edit().putBoolean(KEY_FILES_NOTED, true).apply()
            lines += context.getString(R.string.undo_files_kept)
            long = true
        }
    }
    if (lines.isEmpty()) return
    Flash.show(context, lines.joinToString("\n"), long)
}

/** 同 [io.github.miyu_agent.litemiyu.platform.HintPrefs] 的那一份（应用自己的小记录）。 */
private const val PREFS = "ui"
private const val KEY_FILES_NOTED = "undo_files_noted"
