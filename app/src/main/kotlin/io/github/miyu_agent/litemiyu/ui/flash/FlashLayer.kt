package io.github.miyu_agent.litemiyu.ui.flash

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCompositionContext
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.github.miyu_agent.litemiyu.ui.Motion
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm

/**
 * 页面上提示的那一层（docs/02 第四节「提示」）：放在页面的主题、语言里面（MainActivity），登记给 [Flash]。它自己不画东西，
 * 每一句由 [FlashHost] 开一个小窗口画 [FlashCard]，那个窗口里的 Compose 接在这里（主题、明暗、动态配色、字体大小跟着页面）。
 *
 * 停在哪：页面窗口的顶上让开状态栏、刘海，再让开 56dp 的顶栏（对话页、设置各页、输出页的顶栏都是 56dp），下面空 8dp；左右照让开的边居中，
 * 最宽 560dp（横屏、平板上不拉成一长条）。页面到后台时显示着的那一句拿掉。
 */
@Composable
fun FlashLayer() {
    val view = LocalView.current
    val parent = rememberCompositionContext()
    val density = LocalDensity.current
    val direction = LocalLayoutDirection.current
    val window = LocalWindowInfo.current.containerSize
    val safe = WindowInsets.systemBars.union(WindowInsets.displayCutout)
    val left = safe.getLeft(density, direction)
    val right = safe.getRight(density, direction)
    val geometry = with(density) {
        FlashGeometry(
            top = FlashPlan.top(safe.getTop(density), BAR.roundToPx(), GAP.roundToPx(), window.height, MIN_ROOM.roundToPx()),
            x = (left - right) / 2,
            maxWidth = FlashPlan.maxWidth(window.width, left, right, MARGIN.roundToPx(), CAP.roundToPx()),
            z = 2.dp.toPx(),
            drop = DROP.toPx(),
        )
    }
    val motion = Motion.on()
    val host = remember(view, parent) { FlashHost(view, parent) }
    SideEffect { host.update(geometry, motion) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(host, lifecycle) {
        Flash.attach(host)
        val stop = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_STOP) host.close() }
        lifecycle.addObserver(stop)
        onDispose {
            lifecycle.removeObserver(stop)
            Flash.detach(host)
            host.close()
        }
    }
    FlashDebugHook()
}

/**
 * 一句提示的样子，照 miyu-web 的 `.set-toast`（`packages/settings/style.css`）：浮层的底（同「回到底部」按钮的 `panel`）、1dp 的淡边、
 * 8dp 的圆角、浅浅的影子（影子由窗口的根 [FlashFrame] 画），字比正文小一档（miyu-web 12.5px 对正文 14px，这里 13sp），没有图标；
 * 很长的一句折两行，再长末尾省略（几样合成一条的，一样最多两行，[FlashPlan.maxLines]）。
 *
 * 读屏：照系统的 Toast 会被读出来，不抢焦点。字在出来以后的下一帧才交给读屏的那个节点（`liveRegion`），读屏把它当成「这里的字变了」读一遍
 * （一出来就带着字的节点不一定会被读）；看得见的那段字本身不再给读屏（不读两遍）。
 */
@Composable
internal fun FlashCard(text: String) {
    val c = LocalLm.current
    val shape = RoundedCornerShape(FlashLook.RADIUS_DP.dp)
    var said by remember { mutableStateOf("") }
    LaunchedEffect(text) {
        withFrameNanos { }
        said = text
    }
    // 读屏的节点是整张卡片（摸到卡片的哪里都读这一句）
    Box(
        Modifier
            .semantics {
                testTagsAsResourceId = true
                liveRegion = LiveRegionMode.Polite
                contentDescription = said
            }
            .testTag("flash")
            .background(c.panel, shape)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)
            .padding(horizontal = 14.dp, vertical = 9.dp),
    ) {
        Text(text, color = c.text, style = FlashStyle, maxLines = FlashPlan.maxLines(text), overflow = TextOverflow.Ellipsis, modifier = Modifier.clearAndSetSemantics { })
    }
}

internal object FlashLook {
    /** 圆角（miyu-web `--r-8`）。 */
    const val RADIUS_DP = 8f
}

private val FlashStyle = TextStyle(fontSize = 13.sp, lineHeight = 18.sp)
private val BAR = 56.dp
private val GAP = 8.dp
private val MARGIN = 16.dp
private val CAP = 560.dp

/** 窗口矮到放不下时，至少给提示留这么高（一行字加上下的边）。 */
private val MIN_ROOM = 48.dp

/** 出来时从上面落下来、收起时往上升走多少（miyu-web `drop-in` / `lift-out` 是 3px，手机上看得出来一点）。 */
private val DROP = 8.dp
