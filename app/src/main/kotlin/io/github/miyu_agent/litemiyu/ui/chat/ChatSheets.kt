package io.github.miyu_agent.litemiyu.ui.chat

import androidx.compose.runtime.Composable
import io.github.miyu_agent.litemiyu.engine.OpenSession
import io.github.miyu_agent.litemiyu.ui.sheets.ModelSheet

/**
 * 对话页的底部面板：换模型（ChatScreen 超过 400 行拆出来的）。这个会话的状态（点用量那一行，[SHEET_STATUS]；加号菜单「跳转消息」开的
 * [SHEET_STATUS_JUMPS] 滚到那一段）由 ChatScreen 画（`ui/side/StatusSheet.kt`，docs/02 第二十节）。
 */
@Composable
internal fun ChatSheets(
    sheet: Int,
    s: OpenSession,
    onPick: (configId: String, value: String) -> Unit,
    onClose: () -> Unit,
) {
    when (sheet) {
        SHEET_MODEL -> ModelSheet(s, onPick = onPick, onDismiss = onClose)
    }
}

internal const val SHEET_NONE = 0
internal const val SHEET_MODEL = 1
internal const val SHEET_STATUS = 6
internal const val SHEET_STATUS_JUMPS = 7
