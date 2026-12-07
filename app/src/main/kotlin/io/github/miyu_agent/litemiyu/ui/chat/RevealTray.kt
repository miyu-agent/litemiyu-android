package io.github.miyu_agent.litemiyu.ui.chat

import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp

/**
 * 矮窗口里贴了图、文件（[active]）：输入框上面那一叠滚到附件区那一行小图露出来，挂在 [io.github.miyu_agent.litemiyu.ui.media.AttachTray]
 * 上（返回的 Modifier）。那一叠平常停在上头看运行状态行（docs/02 第二十八节第 1 条），附件区在它的最下面：横屏键盘开着时那一格只有
 * 一行小图那么高，不滚的话用户贴了图只看见发送键变亮；分屏里放下图以后那一排也被滚上去只露出底边。露的是小图那一段（居中的 [ChatFit.THUMB_SHORT]），不是整个附件区的底：不能看图的那一句挪在小图右边、折行以后比小图高，滚到底只露小图的下半截。
 * 贴的个数（[count]）、那一格的高（[room]，键盘开合、分屏拖动）、附件区自己的高（缩略图读出来、「不能看图」那一句折行以后才定）变了再滚一次，
 * 等这一帧排好了再滚。
 */
@Composable
fun revealTray(active: Boolean, count: Int, room: Dp): Modifier {
    val req = remember { BringIntoViewRequester() }
    val density = LocalDensity.current
    var height by remember { mutableIntStateOf(0) }
    LaunchedEffect(active, count, room, height) {
        if (active && height > 0) {
            withFrameNanos { }
            // 小图在那一行里垂直居中（右边「不能看图」那一句折行以后那一行比小图高）：露小图那一段，不是那一行的上头
            val pad = with(density) { ChatFit.TRAY_PAD.toPx() }
            val thumb = with(density) { ChatFit.THUMB_SHORT.toPx() }
            val middle = pad + (height - pad) / 2f
            val top = (middle - thumb / 2f).coerceAtLeast(0f)
            req.bringIntoView(Rect(0f, top, 1f, top + thumb))
        }
    }
    return Modifier.bringIntoViewRequester(req).onSizeChanged { height = it.height }
}
