package io.github.miyu_agent.litemiyu.ui.drawer

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.dp
import io.github.miyu_agent.litemiyu.engine.SessionDrafts
import io.github.miyu_agent.litemiyu.media.Attacher
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm

/**
 * 正在看的会话换了（[sessionId]）：输入框里的字、附件区里做好了的附件记在原来那个会话名下，换上新会话记着的（同终端 `app/typing.rs`：
 * 切到别的会话，框里的字不该带过去）。附件还有在做的（正在编、正在拷）时附件区留着、跟着人走。
 */
@Composable
fun KeepDraftPerSession(sessionId: String?, input: TextFieldState, attacher: Attacher?, store: SessionDrafts) {
    val last = remember { arrayOfNulls<String>(1) }
    LaunchedEffect(sessionId) {
        val prev = last[0]
        last[0] = sessionId
        if (prev == null || prev == sessionId) return@LaunchedEffect
        val files = attacher?.take()
        store.put(prev, input.text.toString(), files.orEmpty())
        input.clearText()
        val back = sessionId?.let { store.take(it) } ?: return@LaunchedEffect
        if (back.text.isNotEmpty()) input.setTextAndPlaceCursorAtEnd(back.text)
        attacher?.restore(back.attachments)
    }
}

/** 菜单按钮右上角的小点：别的会话在等你、做完了还没看（颜色同会话列表上「没看」的圆点）。叠在图标上画。 */
@Composable
fun MenuDot() {
    val color = LocalLm.current.accent
    Canvas(Modifier.size(24.dp)) {
        drawCircle(color, radius = 3.5.dp.toPx(), center = Offset(size.width - 2.dp.toPx(), 3.dp.toPx()))
    }
}
