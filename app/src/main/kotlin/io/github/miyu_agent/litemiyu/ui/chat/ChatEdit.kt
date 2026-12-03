package io.github.miyu_agent.litemiyu.ui.chat

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.engine.Attachment
import io.github.miyu_agent.litemiyu.engine.ChatItem
import io.github.miyu_agent.litemiyu.engine.Editing
import io.github.miyu_agent.litemiyu.engine.Engine
import io.github.miyu_agent.litemiyu.engine.cancelEdit
import io.github.miyu_agent.litemiyu.engine.sendEdit
import io.github.miyu_agent.litemiyu.engine.startEdit
import io.github.miyu_agent.litemiyu.media.Attacher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.io.File

/**
 * 编辑你说过的一句（docs/02 第十四节第 2 条，照终端 `/edit`：`app/redo.rs` 的 `edit_last`、`submit_edit`，框里改、回车才撤，Esc 取消）：
 * - [start]：这一句的字放进输入框（光标在末尾、键盘弹出），图、文件放进附件区；框里原来没发的记下来。什么都不撤。
 * - [send]：发送时才撤回到这一句之前，成了再发改过的（那一句落回原来的位置：跟随器的 `keep`）；撤不成的字、附件留在框里，说核心的原话。
 *   发出去以后框里原来没发的放回来。
 * - [cancel]（输入框上面那一条的「取消」、返回键）：一切不变，框里原来没发的放回来。
 * 编辑的状态记在会话上（[Editing]）：切到别的会话再切回来还在编辑。
 */
@Stable
class Editor internal constructor(
    private val engine: Engine,
    private val input: TextFieldState,
    private val attacher: Attacher?,
    private val follower: () -> Follower,
    private val scope: CoroutineScope,
    private val context: android.content.Context,
    private val typeAgain: () -> Unit,
) {
    fun start(item: ChatItem.User) {
        scope.launch {
            val already = engine.open.value.editing != null
            // 已经在编辑别的一句：附件区里是那一句的，换掉；框里原来没发的那一份早就记下了
            val before = if (already) emptyList() else attacher?.take()
            if (before == null && attacher != null && !already) {
                Toast.makeText(context, R.string.attach_still_working, Toast.LENGTH_SHORT).show()
                return@launch
            }
            val text = if (already) "" else input.text.toString()
            val got = engine.startEdit(item.key, text, before.orEmpty())
            if (got == null) {
                attacher?.restore(before.orEmpty())
                return@launch
            }
            if (already) attacher?.clear()
            input.setTextAndPlaceCursorAtEnd(got.text)
            attacher?.addPictures(got.pictures.map { Uri.fromFile(File(it)) })
            attacher?.putBackFiles(got.files)
            val lost = got.inline.size + got.missing
            if (lost > 0) Toast.makeText(context, context.resources.getQuantityString(R.plurals.undo_pictures_lost, lost, lost), Toast.LENGTH_LONG).show()
            typeAgain()
        }
    }

    fun cancel() {
        scope.launch {
            val e = engine.cancelEdit() ?: return@launch
            attacher?.clear()
            putBefore(e)
        }
    }

    /** 发送（[text]、[files] 已经从框里、附件区拿走了）。 */
    fun send(text: String, files: List<Attachment>, editing: Editing) {
        val f = follower()
        f.keep(editing.key)
        scope.launch {
            if (engine.sendEdit(text, files)) {
                putBefore(editing)
            } else {
                f.forget()
                val now = input.text.toString()
                input.setTextAndPlaceCursorAtEnd(if (now.isBlank()) text else "$text\n$now")
                attacher?.restore(files)
            }
        }
    }

    private fun putBefore(e: Editing) {
        if (e.beforeText.isNotEmpty()) input.setTextAndPlaceCursorAtEnd(e.beforeText) else input.clearText()
        attacher?.restore(e.beforeFiles)
    }
}

@Composable
fun rememberEditor(engine: Engine, editing: Boolean, input: TextFieldState, attacher: Attacher?, follower: Follower, typeAgain: () -> Unit): Editor {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val f by rememberUpdatedState(follower)
    val again by rememberUpdatedState(typeAgain)
    val editor = remember(engine, input, attacher) { Editor(engine, input, attacher, { f }, scope, context, { again() }) }
    // 返回键先取消编辑（菜单、面板开着时它们自己的返回键在后面登记，先收它们）
    BackHandler(enabled = editing) { editor.cancel() }
    return editor
}

/** 恢复撤回成了（[Engine.restored]）：撤回时放回框里的那句话，框里还是它、没动过的一并收回（miyu-web `/restore`），免得再发一遍。 */
@Composable
fun RestoredEffect(engine: Engine, sessionId: String?, input: TextFieldState) {
    val current by rememberUpdatedState(sessionId)
    LaunchedEffect(engine) {
        engine.restored.collect { r ->
            if (r.sessionId == current && r.putBack.isNotEmpty() && input.text.toString() == r.putBack) input.clearText()
        }
    }
}
