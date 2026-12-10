package io.github.miyu_agent.litemiyu.ui.chat

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.engine.ChatItem
import io.github.miyu_agent.litemiyu.engine.NoModelFix
import io.github.miyu_agent.litemiyu.engine.OpenSession
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm

/**
 * 发话报「没有可用的模型」时出错那一行下面的那一步（[NoModelFix]）：只给最新一轮、会话的模型还是「未设置模型」时（[lastFooter]，更早的出错是历史，不再招呼人），
 * [add] 为真时是「添加供应商」，否则是「选择模型」（开换模型的面板）。看着子代理时没有（子代理的模型不归这里换）。
 */
@Immutable
class ModelFix(val lastFooter: String?, val add: Boolean, val open: () -> Unit)

val LocalModelFix = compositionLocalOf<ModelFix?> { null }

/** 对话页给正文的那一份；只在最新一轮、能不能换变了时换一份（流式时不跟着变）。 */
@Composable
internal fun rememberModelFix(s: OpenSession, openModels: () -> Unit, addProvider: () -> Unit): ModelFix {
    // 已经换了模型的不再招呼（下一句照常说，这一行没用了）
    val last = s.items.lastOrNull { it is ChatItem.Footer }?.key?.takeIf { s.agent == null && NoModelFix.unset(s.model) }
    val add = NoModelFix.needsProvider(s.model)
    return remember(last, add) { ModelFix(last, add, if (add) addProvider else openModels) }
}

/** 「选择模型」触摸的范围多出来的那截往上伸的份（[touchAtLeast]）。 */
private const val FIX_TOUCH_UP = 0.3f

/** 出错那一行下面的一行强调色的字，点了开换模型的面板或者去添加供应商；上下留够点的地方。 */
@Composable
internal fun ModelFixLink(fix: ModelFix) {
    Text(
        stringResource(if (fix.add) R.string.add_provider else R.string.choose_model),
        color = LocalLm.current.accent,
        style = SmallStyle,
        // 看着的位置、行距不变（上下留 6/10dp），点得到的范围上下伸到 48dp（[touchAtLeast]，排版只占原来的高）：多出来的往上只伸三成
        // （上面是出错那一行，选得了字），其余往下伸进这一轮下沿的空
        modifier = Modifier
            .touchAtLeast(LINK_TOUCH_MIN, up = FIX_TOUCH_UP)
            .clickable(role = Role.Button, onClick = fix.open)
            .touchContent(FIX_TOUCH_UP)
            .padding(top = 6.dp, bottom = 10.dp, end = 16.dp)
            .testTag("model_fix"),
    )
}
