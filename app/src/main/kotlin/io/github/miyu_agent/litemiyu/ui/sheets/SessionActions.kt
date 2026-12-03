package io.github.miyu_agent.litemiyu.ui.sheets

import androidx.compose.runtime.staticCompositionLocalOf
import io.github.miyu_agent.litemiyu.engine.Retitle

/**
 * 对一个会话能做的几件事（抽屉里会话的菜单、「这个会话」面板共用一份，App 这一层给）：[rename] 改名（核心不能改名的是 null）、
 * [export] 导出（不是正在看的会话先切过去）、[copyId] 复制完整的会话编号。
 */
class SessionActions(
    val rename: ((sessionId: String, how: Retitle) -> Unit)?,
    val export: (sessionId: String) -> Unit,
    val copyId: (sessionId: String) -> Unit,
)

/** 页面上拿 [SessionActions] 的地方（App 给；预览、测试里没有的是 null，入口不画）。 */
val LocalSessionActions = staticCompositionLocalOf<SessionActions?> { null }
