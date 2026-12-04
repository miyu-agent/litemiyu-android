package io.github.miyu_agent.litemiyu.ui.chat

import androidx.compose.runtime.Composable
import io.github.miyu_agent.litemiyu.engine.OpenSession
import io.github.miyu_agent.litemiyu.ui.sheets.EditsSheet
import io.github.miyu_agent.litemiyu.ui.sheets.JumpSheet
import io.github.miyu_agent.litemiyu.ui.sheets.ModelSheet
import io.github.miyu_agent.litemiyu.ui.sheets.SessionSheet

/** 对话页的底部面板：换模型、这个会话、跳转消息、文件修改（ChatScreen 超过 400 行拆出来的）。 */
@Composable
internal fun ChatSheets(
    sheet: Int,
    s: OpenSession,
    onPick: (configId: String, value: String) -> Unit,
    onJump: (key: String) -> Unit,
    onClose: () -> Unit,
    noFileAccess: Boolean,
    canChangeDir: Boolean,
    onPickDir: () -> Unit,
    onGrantFiles: () -> Unit,
) {
    when (sheet) {
        SHEET_MODEL -> ModelSheet(s, onPick = onPick, onDismiss = onClose)
        SHEET_SESSION -> SessionSheet(
            s,
            onDismiss = onClose,
            noFileAccess = noFileAccess,
            canChangeDir = canChangeDir,
            onPickDir = {
                onClose()
                onPickDir()
            },
            onGrantFiles = {
                onClose()
                onGrantFiles()
            },
        )
        SHEET_JUMP -> JumpSheet(s, onJump = { key -> onClose(); onJump(key) }, onDismiss = onClose)
        SHEET_EDITS -> EditsSheet(s, onDismiss = onClose)
    }
}

internal const val SHEET_NONE = 0
internal const val SHEET_MODEL = 1
internal const val SHEET_SESSION = 2
internal const val SHEET_JUMP = 3
internal const val SHEET_EDITS = 4
internal const val SHEET_JOBS = 5
