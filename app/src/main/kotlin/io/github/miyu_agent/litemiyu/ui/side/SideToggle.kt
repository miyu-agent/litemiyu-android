package io.github.miyu_agent.litemiyu.ui.side

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.ui.chat.Tl
import io.github.miyu_agent.litemiyu.ui.chat.animClock
import io.github.miyu_agent.litemiyu.ui.chat.reducedMotion
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm

/**
 * 顶栏右边开右侧边栏的按钮（miyu-web 仪表盘的右栏开关 `.dash-toggle`，图标 `panel-right`）：关着、有东西在跑时按钮上一个转圈的小环
 * （miyu-web `badgeOf` 的 `running`、`.dash-badge.is-running`：一圈淡的强调色，上面一段强调色在转，0.9 秒一圈）。尺寸照 miyu-web 的比例
 * 放大（16px 的图标上 8px 的环，这里 24dp 的图标上 12dp），压在图标的右上角：环的右沿和图标画出来的矩形的右沿齐、往上伸出 3dp（2026-12-07 起；
 * 原来照 miyu-web 环心压在矩形的角上，往右伸出 6dp，真机上贴着屏幕右边被裁掉一截）。环画在按钮外面（M3 的按钮照圆形裁切里面的东西）。[running] 是主会话里在跑的后台任务几个
 * （连孙辈，[io.github.miyu_agent.litemiyu.acp.JobList.runningAll]，和卡片头上「N 个运行中」同一个数）。转圈走共用的那一块表（每秒 20 拍），只在画的时候读。
 */
@Composable
fun SideToggle(side: SideState?, enabled: Boolean, running: Int) {
    val c = LocalLm.current
    val badge = SideTasks.badge(running, open = side?.target == true)
    val state = if (badge != null) stringResource(R.string.jobs_count_running, running) else ""
    // 小环画在按钮外面（按钮自己照圆形裁切），和图标同一个中心算位置；按钮的大小、位置、能点的范围不变
    Box(contentAlignment = Alignment.Center) {
        IconButton(
            onClick = { side?.open() },
            enabled = enabled && side != null,
            modifier = Modifier.semantics { if (state.isNotEmpty()) stateDescription = state }.testTag("side_open"),
        ) {
            Icon(SideIcons.PanelRight, stringResource(R.string.side_open), tint = if (enabled) c.text else c.faint)
        }
        if (badge == SideTasks.Badge.RUNNING) {
            // 图标 24dp 居中；环的右沿和图标画出来的矩形的右沿齐（不往右伸出图标：真机上原来往右多出 6dp、贴着屏幕右边被裁掉一截，
            // 2026-12-07），离屏幕右边和图标一样远；往上伸出 3dp
            RunningBadge(Modifier.offset(x = (ICON - BADGE) / 2 - INK_INSET, y = (BADGE - ICON) / 2 - 3.dp).testTag("side_badge"))
        }
    }
}

private val ICON = 24.dp
private val BADGE = 12.dp

/** 图标画出来的矩形（4..20，线宽 2）的右沿离 24dp 那一格的右边：3dp（帮手一百一十一在截图上量的，9 像素）。 */
private val INK_INSET = 3.dp

/** 转圈的小环：12dp，环宽 3dp（miyu-web 8px、2px 的一倍半）。 */
@Composable
private fun RunningBadge(modifier: Modifier) {
    val accent = LocalLm.current.accent
    val clock = if (reducedMotion()) null else animClock()
    val t0 = remember { clock?.peek() ?: 0L }
    Canvas(modifier.size(12.dp)) {
        val w = 3.dp.toPx()
        val inset = w / 2
        val box = Size(size.width - w, size.height - w)
        val turn = clock?.let { ((it.millis - t0).mod(Tl.SPIN_MS.toLong())) * 360f / Tl.SPIN_MS } ?: 0f
        drawArc(accent.copy(alpha = 0.25f), 0f, 360f, false, Offset(inset, inset), box, style = Stroke(w))
        drawArc(accent, turn - 135f, 90f, false, Offset(inset, inset), box, style = Stroke(w))
    }
}
