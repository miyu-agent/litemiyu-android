package io.github.miyu_agent.litemiyu.ui.sheets

import io.github.miyu_agent.litemiyu.ui.theme.selectChipColors
import io.github.miyu_agent.litemiyu.ui.settings.DialogTags
import androidx.compose.foundation.text.input.rememberTextFieldState
import io.github.miyu_agent.litemiyu.ui.settings.PickRow
import io.github.miyu_agent.litemiyu.ui.SearchField
import io.github.miyu_agent.litemiyu.ui.NoMatch
import io.github.miyu_agent.litemiyu.engine.Search
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.acp.ConfigOption
import io.github.miyu_agent.litemiyu.engine.OpenSession
import io.github.miyu_agent.litemiyu.ui.chat.SmallStyle
import io.github.miyu_agent.litemiyu.ui.markdown.BodyStyle
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm

/**
 * 换模型（状态行点开）：模型的列表来自会话的配置项（核心给的 `model`）；这个模型有思考程度（`effort`）时，同一个面板里
 * 选档位。选了就发 session/set_config_option。
 *
 * - 打开时列表滚到当前选中的那一个（miyu-web `model-menu.js` 打开时 `mark` 当前那一行并滚进视野），上面露一行。
 * - 选了模型：核心回来的新模型没有思考程度可选就关面板；有的留着让人选档位（miyu-web 的菜单选了不关，那是电脑上的浮层、
 *   点别处就收；手机上的面板要往下拖才收，2026-12-03 协调者定）。
 */
@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun ModelSheet(s: OpenSession, onPick: (configId: String, value: String) -> Unit, onDismiss: () -> Unit) {
    val c = LocalLm.current
    val model = s.model ?: return
    val sheetState = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded))
    // 刚选的模型：核心回来的选项里它成了当前的那一个时，看它有没有思考程度（模型和档位在同一个回复里一起换）
    var picked by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(picked, model.currentValue, s.effort == null) {
        if (picked == null || model.currentValue != picked) return@LaunchedEffect
        picked = null
        if (s.effort == null) {
            sheetState.hide()
            onDismiss()
        }
    }
    val list = rememberLazyListState(initialFirstVisibleItemIndex = (model.options.indexOfFirst { it.value == model.currentValue } - 1).coerceAtLeast(0))
    ModalBottomSheet(onDismissRequest = onDismiss, modifier = DialogTags, sheetState = sheetState) {
        Text(
            stringResource(R.string.models) + "  " + model.options.size,
            color = c.dim,
            style = SmallStyle,
            modifier = Modifier.padding(horizontal = 20.dp),
        )
        // 模型多于 8 个时上面有搜索框，按模型名（显示名、编号）筛。
        val search = rememberTextFieldState()
        val query = search.text.toString()
        val searching = Search.shown(model.options.size)
        val shown = if (searching) Search.filter(model.options, query) { listOf(it.name, it.value) } else model.options
        if (searching) {
            SearchField(
                search,
                stringResource(R.string.search_models),
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                tag = "model_search",
            )
        }
        LazyColumn(Modifier.heightIn(max = 420.dp).padding(top = 4.dp), state = list) {
            if (shown.isEmpty()) item { NoMatch() }
            items(shown, key = { it.value }) { o ->
                val current = o.value == model.currentValue
                PickRow(o.name, o.description, selected = current, enabled = true, tag = "model_${o.value}") {
                    if (!current) {
                        picked = o.value
                        onPick(ConfigOption.MODEL, o.value)
                    }
                }
            }
        }
        val effort = s.effort
        if (effort != null) {
            Text(
                stringResource(R.string.effort),
                color = c.dim,
                style = SmallStyle,
                modifier = Modifier.padding(start = 20.dp, top = 12.dp),
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
            ) {
                for (o in effort.options) {
                    FilterChip(
                        selected = o.value == effort.currentValue,
                        onClick = { onPick(ConfigOption.EFFORT, o.value) },
                        label = { Text(o.name) },
                        colors = selectChipColors(),
                        modifier = Modifier.heightIn(min = 48.dp).testTag("effort_${o.value}"),
                    )
                }
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}
