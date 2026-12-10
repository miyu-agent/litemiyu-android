package io.github.miyu_agent.litemiyu.ui.settings

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.engine.Cleared

/**
 * 删一家供应商、一个模型时连带清掉了几项（[cleared] 是配置键，核心回的 `cleared`，docs/01 第三十三节）：照终端删完的状态行写
 * 「已删除，并已清空 默认对话模型、旗舰」。什么都没清的不写（删掉的那一行没了就是删成了）。名字同终端设置页「默认模型」「模型分级」两页；
 * 认不得的键照原样写。
 */
@Composable
fun ClearedOutcome(cleared: List<String>) {
    if (cleared.isEmpty()) return
    val names = cleared.map { key ->
        when (key) {
            Cleared.CHAT -> stringResource(R.string.default_chat)
            Cleared.VISION -> stringResource(R.string.default_vision)
            Cleared.FLAGSHIP -> stringResource(R.string.tier_flagship)
            Cleared.NORMAL -> stringResource(R.string.tier_normal)
            Cleared.LITE -> stringResource(R.string.tier_lite)
            else -> key
        }
    }
    Outcome(stringResource(R.string.deleted_cleared, names.joinToString(stringResource(R.string.list_sep))), ok = true, Modifier.testTag("deleted_cleared"))
}
