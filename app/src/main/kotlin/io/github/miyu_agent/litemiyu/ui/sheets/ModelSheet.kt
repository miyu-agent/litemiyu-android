package io.github.miyu_agent.litemiyu.ui.sheets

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
 * 选档位。选了就发 session/set_config_option，面板不关（换了模型以后档位会变，可以接着选）。
 */
@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun ModelSheet(s: OpenSession, onPick: (configId: String, value: String) -> Unit, onDismiss: () -> Unit) {
    val c = LocalLm.current
    val model = s.model ?: return
    ModalBottomSheet(onDismissRequest = onDismiss, modifier = DialogTags, sheetState = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded))) {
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
        LazyColumn(Modifier.heightIn(max = 420.dp).padding(top = 4.dp)) {
            if (shown.isEmpty()) item { NoMatch() }
            items(shown, key = { it.value }) { o ->
                val current = o.value == model.currentValue
                PickRow(o.name, o.description, selected = current, enabled = true, tag = "model_${o.value}") {
                    onPick(ConfigOption.MODEL, o.value)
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
                        modifier = Modifier.heightIn(min = 48.dp).testTag("effort_${o.value}"),
                    )
                }
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}
