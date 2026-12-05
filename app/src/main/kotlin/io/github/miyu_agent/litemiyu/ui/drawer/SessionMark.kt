package io.github.miyu_agent.litemiyu.ui.drawer

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.engine.SessionActivity
import io.github.miyu_agent.litemiyu.engine.Unseen
import io.github.miyu_agent.litemiyu.ui.chat.AnimClock
import io.github.miyu_agent.litemiyu.ui.chat.TlIcons
import io.github.miyu_agent.litemiyu.ui.chat.animClock
import io.github.miyu_agent.litemiyu.ui.chat.reducedMotion
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm
import io.github.miyu_agent.litemiyu.ui.theme.Mono

/**
 * 会话列表上标题前面那一格的记号（照 miyu-web `src/ui/sidebar.js` 的 `lead()`、`styles/sidebar.css` 的 `.session-lead`）：
 * 在等你回答、确认的是警告色的问号（先于别的）；在跑的是金色的点阵转圈（只有后台命令、子代理在跑的同一个转圈画成暗色）（⠋⠙⠹…，每 [SPIN_MS] 毫秒一帧，照墙上的钟算、同一屏的
 * 转圈都是同一帧）；做完了还没看的是强调色的小圆点；出错了还没看的同一个圆点画成错误色（miyu-web 没有这一样，应用自己加的）。
 * 别的空着（[marked] 为假，抽屉那一行不留这一格）。
 *
 * [moving] 为假（抽屉关着）时转圈停在第一帧、不走表：抽屉关着时一拍都不多画。走的是共用的那一块表（[AnimClock]，每秒 20 拍），
 * 只在画的那一步读，不重组。
 */
@Composable
fun SessionMark(a: SessionActivity?, moving: Boolean, modifier: Modifier = Modifier, mail: Boolean = false) {
    val c = LocalLm.current
    Box(modifier.size(18.dp), contentAlignment = Alignment.Center) {
        when {
            a == null && !mail -> Unit
            a == null -> MailDot()
            a.waiting -> {
                val label = stringResource(R.string.mark_waiting)
                Icon(TlIcons.Help, label, tint = c.warn, modifier = Modifier.size(15.dp))
            }
            a.running -> Spinner(c.warn, moving && !reducedMotion())
            // 只有后台命令、子代理在跑：同一个转圈画成暗色（miyu-web 子代理在跑时父会话的转圈 `.is-kids`，text-soft）
            a.jobs > 0 -> Spinner(c.dim, moving && !reducedMotion(), R.string.mark_jobs)
            a.unseen != null -> {
                val label = stringResource(if (a.unseen == Unseen.FAILED) R.string.mark_unseen_failed else R.string.mark_unseen)
                val color = if (a.unseen == Unseen.FAILED) c.error else c.accent
                Canvas(Modifier.size(11.dp).semantics { contentDescription = label }) {
                    drawCircle(color, radius = 3.5.dp.toPx())
                }
            }
            mail -> MailDot()
        }
    }
}

/**
 * [SessionMark] 画不画东西（和它的 `when` 一一对应）。抽屉里平常不给记号留一格，只在这是真的时候才让出那一格（docs/02 第三节的 2）。
 * 只开着循环的不算（循环写在这一行右端，[SessionRow]）。
 */
internal fun marked(a: SessionActivity?, mail: Boolean): Boolean =
    mail || a != null && (a.waiting || a.running || a.jobs > 0 || a.unseen != null)

/**
 * 别的会话发来的话还留着、没处理（核心 `session/list` 的 `_meta.litemiyu.mail`，docs/02 第二十二节）：miyu-web 侧边栏没有对应的标记，
 * 用「做完了还没看」的那个强调色小圆点（同一类：有新东西等你看），读屏写「有留着的消息」。点进去（载入）以后核心处理，标记跟着列表没了。
 */
@Composable
private fun MailDot() {
    val c = LocalLm.current
    val label = stringResource(R.string.peer_mail)
    Canvas(Modifier.size(11.dp).semantics { contentDescription = label }) {
        drawCircle(c.accent, radius = 3.5.dp.toPx())
    }
}

/** 点阵转圈（miyu-web `resources/layout.json` 的 `session_spinner`）：十帧先排好版，走表时只换画哪一帧。 */
@Composable
private fun Spinner(color: Color, moving: Boolean, labelRes: Int = R.string.mark_running) {
    val label = stringResource(labelRes)
    val measurer = rememberTextMeasurer()
    val frames = remember(measurer, color) {
        FRAMES.map { measurer.measure(it, TextStyle(fontFamily = Mono, fontSize = 20.sp, lineHeight = 20.sp, color = color)) }
    }
    val clock: AnimClock? = if (moving) animClock() else null
    Canvas(Modifier.size(18.dp).semantics { contentDescription = label }) {
        val k = clock?.let { ((it.millis / SPIN_MS) % FRAMES.size).toInt() } ?: 0
        val f = frames[k]
        drawText(f, topLeft = Offset((size.width - f.size.width) / 2f, (size.height - f.size.height) / 2f))
    }
}

private val FRAMES = listOf("⠋", "⠙", "⠹", "⠸", "⠼", "⠴", "⠦", "⠧", "⠇", "⠏")

/** 一帧多久（miyu-web `session_spinner_ms`）。 */
private const val SPIN_MS = 90L
