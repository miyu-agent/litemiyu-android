package io.github.miyu_agent.litemiyu.ui.chat

import androidx.compose.runtime.Composable
import io.github.miyu_agent.litemiyu.engine.OpenSession
import io.github.miyu_agent.litemiyu.ui.sheets.ModelSheet

/** 对话页的底部面板：换模型（ChatScreen 超过 400 行拆出来的）。「这个会话」、跳转消息、文件修改在右侧边栏里（ui/side，docs/02 第十八节）。 */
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
internal const val SHEET_JOBS = 5
