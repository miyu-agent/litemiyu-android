package io.github.miyu_agent.litemiyu.ui.chat

import androidx.compose.runtime.Composable
import io.github.miyu_agent.litemiyu.engine.OpenSession
import io.github.miyu_agent.litemiyu.ui.sheets.ModelSheet

/**
 * 对话页的底部面板：换模型（ChatScreen 超过 400 行拆出来的）。这个会话的状态（点用量那一行，[SHEET_STATUS]）、跳转消息（加号菜单
 * 「跳转消息」、`/jump`，[SHEET_JUMPS]）由 ChatSide 画（`ui/side/StatusSheet.kt`、`JumpSheet.kt`，docs/02 第二十节）。
 */
@Composable
internal fun ChatSheets(
    sheet: Int,
    s: OpenSession,
    query: String,
    onPick: (configId: String, value: String) -> Unit,
    onClose: () -> Unit,
    onAddProvider: () -> Unit,
) {
    // 一个能选的模型都没有时面板上给「添加供应商」（[ModelSheet]）：先收面板再去
    val add = { onClose(); onAddProvider() }
    when (sheet) {
        // `/model 名字` 对不上时搜索里放着写的字；`/effort` 直接展开思考程度（ChatCommands.kt）
        SHEET_MODEL -> ModelSheet(s, onPick = onPick, onDismiss = onClose, query = query, onAddProvider = add)
        SHEET_EFFORT -> ModelSheet(s, onPick = onPick, onDismiss = onClose, effortOpen = true, onAddProvider = add)
    }
}

internal const val SHEET_NONE = 0
internal const val SHEET_MODEL = 1
internal const val SHEET_EFFORT = 2
internal const val SHEET_STATUS = 6
internal const val SHEET_JUMPS = 7

/** 换预设的面板（`/preset`、「这个会话」里的「切换预设」，ChatSide 画）。 */
internal const val SHEET_PRESET = 8
