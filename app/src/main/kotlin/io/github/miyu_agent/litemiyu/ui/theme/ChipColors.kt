package io.github.miyu_agent.litemiyu.ui.theme

import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.SelectableChipColors
import androidx.compose.runtime.Composable

/**
 * 几个里选一个的小按钮（外观页的明暗、换模型面板的思考程度）选中的样子：强调色的淡底（miyu-web 选中用 `--accent-soft`）。
 * 容器色和背景只差一点，选中的看不出来；用强调色 24% 的淡底，深色、浅色下都看得出。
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
