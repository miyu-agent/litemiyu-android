package io.github.miyu_agent.litemiyu.ui.chat

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imeAnimationTarget
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 键盘的动画（系统的 `WindowInsetsAnimation`，Compose 的 [WindowInsets.ime] 每一帧跟着它变）：现在离要去的地方还差多少。
 * 键盘在动时，同一刻发生的别的高度变化跟着键盘的进度走（[Follower] 还没滑完的、[Unfold] 运行状态行长出来），和键盘同时开始、
 * 同时停，几样加在一起的移动是同一条曲线，不先往下再往上（docs/02 第十一节第 1 条：键盘的高度变化是跟随器的目标的一部分）。
 * 读的时候不登记，不引起重组。
 */
@Stable
class Ime(private val now: WindowInsets, private val target: WindowInsets, private val density: Density) {
    /** 键盘还要走多少像素；不在动是 0。 */
    fun left(): Int = Snapshot.withoutReadObservation { abs(target.getBottom(density) - now.getBottom(density)) }

    /** 键盘在往下收（要去的比现在露着的矮）。 */
    fun closing(): Boolean = Snapshot.withoutReadObservation { target.getBottom(density) < now.getBottom(density) }

    /** 键盘现在露着多高。 */
    fun shown(): Int = Snapshot.withoutReadObservation { now.getBottom(density) }

    /** 同 [shown]，但登记读：在排版里读，键盘一动这一块就跟着重排（同一帧）。 */
    fun shownNow(): Int = now.getBottom(density)
}

val LocalIme = staticCompositionLocalOf<Ime?> { null }

/**
 * [Unfold] 跟着键盘走的这一段：从 [from] 到 [to]，键盘开始时露着 [start]、还要走 [left0] 像素。进度照键盘真的走了多少算（[Ime.shownNow]
 * 离 [start] 多远），不照「还差多少」算：键盘刚弹出的头几帧目标还没报上来，「还差 0」会被当成已经走完，这一块先整个长出来再缩回 0、
 * 再跟着键盘长（h48 量到点「编辑」时输入框上面一帧高出 132 像素又落回去）。
 */
private class KeyboardFollow(val from: Float, val to: Float, val left0: Int, val start: Int) {
    fun at(ime: Ime?): Float {
        val moved = abs((ime?.shownNow() ?: start) - start).toFloat()
        return from + (to - from) * (moved / left0).coerceIn(0f, 1f)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun rememberIme(): Ime {
    val now = WindowInsets.ime
    val target = WindowInsets.imeAnimationTarget
    val d = LocalDensity.current
    return remember(now, target, d) { Ime(now, target, d) }
}

/**
 * 在流里占着地方的一块出来、收回去（miyu-web `unfold`：高度从 0 长出来、收回 0，里面贴着下沿、淡入淡出）：
 * 平常照一段收起的时长和曲线（[Tl.FOLD_MS]、[Tl.Ease]，docs/02 第十一节第 2 条），收到一半又要出来的从当时的高度接着走；
 * 出来的那一刻键盘在动（发送时键盘在收），高度跟着键盘的进度走，和键盘同时停。系统「移除动画」时直接到位。
 * 高度只在排版里读，透明度只在图层里读，不重组。收着的时候不画 [content]。
 * 输入框上面那一叠里的每一样（docs/02 第十一节第 20 条）都用它：[grow] 为真的第一次画就从 0 长出来（一叠已经在了、后来多的一行），
 * 不然第一次画直接到位（整叠一起出来、换了会话）；收回 0 停下以后调 [onGone]（一行没了的，这时才拿掉，[DockRows]）。
 */
@Composable
fun Unfold(
    visible: Boolean,
    name: String,
    modifier: Modifier = Modifier,
    grow: Boolean = false,
    onGone: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val frac = remember { Animatable(if (visible && !grow) 1f else 0f) }
    val keyboard = remember { mutableStateOf<KeyboardFollow?>(null) }
    val ime = LocalIme.current
    val still = reducedMotion()
    LaunchedEffect(visible, still) {
        val to = if (visible) 1f else 0f
        // 上一段跟着键盘走到一半被打断（一轮很快结束、点了别的）：它停在哪就从哪接着走，跟键盘的那一份交回来。不交回的话排版一直读那一份
        // 旧的，下次出来时先整个长出来再缩回（h48 量到点「编辑」时输入框上面一帧高出 132 像素又落回去、编辑那一条最后没出来）
        keyboard.value?.let { k ->
            frac.snapTo(k.at(ime))
            keyboard.value = null
        }
        if (still) {
            frac.snapTo(to)
            if (!visible) onGone?.invoke()
            return@LaunchedEffect
        }
        // 已经在那儿了（第一次画、换了会话）：不走一段原地不动的动画（白白出 380 毫秒的帧）
        if (frac.value == to && !frac.isRunning) {
            if (!visible) onGone?.invoke()
            return@LaunchedEffect
        }
        MotionTrace.start(name, "$name 的高度")
        try {
            var left0 = ime?.left() ?: 0
            // 键盘露着（刚点了发送）：等它开始动（最多 10 帧）
            if (left0 == 0 && ime != null && ime.shown() > 0) {
                for (i in 0 until 10) {
                    withFrameNanos { }
                    left0 = ime.left()
                    if (left0 > 0) break
                }
            }
            if (ime != null && left0 > 0) {
                // 跟着键盘：高度在排版那一步照键盘现在的位置算（[keyboard]），和键盘是同一帧的数；键盘停了定在终点
                keyboard.value = KeyboardFollow(frac.value, to, left0, ime.shown())
                while (ime.left() > 0) withFrameNanos { }
                keyboard.value = null
                frac.snapTo(to)
            } else {
                frac.animateTo(to, tween(Tl.FOLD_MS, easing = Tl.Ease))
            }
        } finally {
            MotionTrace.stop(name)
        }
        if (!visible) onGone?.invoke()
    }
    val drawn by remember { derivedStateOf { frac.value > 0f } }
    // 在收的这一块收完要让出来多少，记给跟随器（[DockMotion]）；外面那一层在收的不另记
    val owner = remember { Any() }
    val outerFolding = LocalFolding.current
    // 吃掉的垫的空白记在走着的那一层上（[DockLedger]）：外面一层在走（整叠出来、收回）时里面的不另记
    val node = remember { UnfoldNode() }
    val parent = LocalUnfoldNode.current
    node.parent = parent
    DisposableEffect(owner) { onDispose { DockMotion.gone(owner) } }
    if (!drawn && !visible) {
        DockMotion.clear(owner)
        return
    }
    Box(
        modifier
            // 在收的那一段只是收之前最后的样子：点不到、读屏不读（docs/02 第十一节第 20 条：一行没了留在原处收完才拿掉，但它已经不在了，
            // 撤回了的排着的话、做完了的子代理、点掉了的提示条不能再点出动作）。在长出来的已经在了，照常点
            .then(if (visible) Modifier else Modifier.inert())
            // 只在收、出来的那一段裁边（高比里面矮）；出来停稳了不裁：里面能点的小东西触摸的范围伸出这一块（[touchAtLeast]）时点得到
            .graphicsLayer { clip = keyboard.value != null || frac.value < 1f }
            .layout { m, c ->
                val f = keyboard.value?.at(ime) ?: frac.value
                node.moving = f != (if (visible) 1f else 0f)
                val p = m.measure(c)
                val h = (p.height * f).roundToInt()
                DockMotion.set(owner, if (!visible && !outerFolding) h else 0)
                // 在长的还差多少（外面那一层也在长的，里面这一截照它现在的高算进外面那一层里，这里记里面自己还差的）
                DockMotion.setGrowing(owner, if (visible) p.height - h else 0)
                if (node.moving && parent?.anyMoving() != true) DockMotion.ledger.report(owner, h) else DockMotion.ledger.still(owner, h)
                layout(p.width, h) { p.placeWithLayer(0, h - p.height) { alpha = f } }
            },
    ) { CompositionLocalProvider(LocalFolding provides (outerFolding || !visible), LocalUnfoldNode provides node, content = content) }
}

/**
 * [Unfold] 收回去的那一段照收之前最后的样子画：交回 [shown] 为真时最后一次的 [value]（[shown] 为假时不再更新）。不然里面的行在收的第一帧
 * 就没了，整块一下矮一截、只剩一点慢慢收（一个属性两个动法）。
 */
@Composable
fun <T> lastShown(shown: Boolean, value: T): T {
    val held = remember { Held(value) }
    if (shown) held.value = value
    return held.value
}

private class Held<T>(var value: T)

/** 一层 [Unfold] 这一帧在不在走（排版时写，里面的那几层排版时读）。 */
private class UnfoldNode {
    var moving = false
    var parent: UnfoldNode? = null
    fun anyMoving(): Boolean = moving || parent?.anyMoving() == true
}

private val LocalUnfoldNode = compositionLocalOf<UnfoldNode?> { null }

/** 外面有一层 [Unfold] 在收（里面的不另记 [DockMotion]）。 */
private val LocalFolding = compositionLocalOf { false }

/** 里面的东西点不到、读屏不读：按下去的在最先的那一趟就吃掉（里面的 clickable 只认没被吃掉的按下），语义整个清掉。 */
private fun Modifier.inert(): Modifier = pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
    }
}.clearAndSetSemantics { }

