package io.github.miyu_agent.litemiyu.ui.theme

import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.SelectableChipColors
import androidx.compose.runtime.Composable

/**
 * 几个里选一个的小按钮（外观页的明暗、换模型面板的思考程度）选中的样子：强调色的淡底（miyu-web 选中用 `--accent-soft`）。
 * 原来用的容器色在内置配色的深色下和背景只差一点（对比度 1.17），选中的看不出来；强调色 24% 的淡底在深色下是 1.59、浅色下 1.31
 * （照 Tokyo Night 的背景和强调色算的）。
 */
@Composable
fun selectChipColors(): SelectableChipColors {
    val c = LocalLm.current
    return FilterChipDefaults.filterChipColors(
        selectedContainerColor = c.accent.copy(alpha = SELECTED_ALPHA),
        selectedLabelColor = c.text,
    )
}

private const val SELECTED_ALPHA = 0.24f
