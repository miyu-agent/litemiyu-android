package io.github.miyu_agent.litemiyu.ui.chat

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * 点了收起那一行、一步那一行：在展开、收起的动画里钉住被点的这一行（miyu-web `follow.js` 的 `toggled`：内容往下长，被点的那一行
 * 不动）。钉的事由列表的位置唯一的主人 [Follower] 做（[Follower.pinFor]）：被点的那一行上面的都不动，照最上面那一行钉；跟着最新的、
 * 在底下的先拿底下垫的空白，不满一屏的往下长、往上收，上面一个像素不动。原来这里自己滚列表（第二个主人）：垫着空白时把列表滚离了
 * 底，钉完被当成人翻上去了（h49）。
 */
class Pinner(val follower: Follower) {
    fun pin() {
        follower.pinFor(Tl.FOLD_MS + 200L)
    }
}

val LocalPinner = staticCompositionLocalOf<Pinner?> { null }

/** 被点的那一行：[pin] 告诉列表钉住。 */
class PinTarget(private val pinner: Pinner?) {
    fun pin() {
        pinner?.pin()
    }
}

@Composable
fun rememberPinTarget(): PinTarget {
    val pinner = LocalPinner.current
    return remember(pinner) { PinTarget(pinner) }
}
