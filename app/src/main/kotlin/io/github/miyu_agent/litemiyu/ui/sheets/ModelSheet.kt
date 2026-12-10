package io.github.miyu_agent.litemiyu.ui.sheets

import io.github.miyu_agent.litemiyu.ui.WindowFit
import io.github.miyu_agent.litemiyu.ui.settings.DialogTags
import androidx.compose.foundation.text.input.rememberTextFieldState
import io.github.miyu_agent.litemiyu.ui.settings.PickRow
import io.github.miyu_agent.litemiyu.ui.SearchField
import io.github.miyu_agent.litemiyu.ui.NoMatch
import io.github.miyu_agent.litemiyu.engine.Search
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.ExperimentalMaterial3Api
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
import io.github.miyu_agent.litemiyu.engine.NoModelFix
import io.github.miyu_agent.litemiyu.engine.OpenSession
import io.github.miyu_agent.litemiyu.ui.LmIcons
import io.github.miyu_agent.litemiyu.ui.settings.MenuRow
import androidx.compose.material3.Icon
import io.github.miyu_agent.litemiyu.ui.chat.SmallStyle
import io.github.miyu_agent.litemiyu.ui.markdown.BodyStyle
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm

/**
 * 换模型（状态行点开）：没有默认模型的会话，当前的是核心给的「未设置模型」那一项（值是空的，docs/01 第三十四节），照别的一样列、打勾；模型的列表来自会话的配置项（核心给的 `model`）；这个模型有思考程度（`effort`）时，同一个面板里
 * 选档位。选了就发 session/set_config_option。
 *
 * - 打开时列表滚到当前选中的那一个（miyu-web `model-menu.js` 打开时 `mark` 当前那一行并滚进视野），上面露一行。
 * - 选了模型：核心回来的新模型没有思考程度可选就关面板；有的留着让人选档位（miyu-web 的菜单选了不关，那是电脑上的浮层、
 *   点别处就收；手机上的面板要往下拖才收，2026-12-03 协调者定）。
 * - 打 `/model 名字` 对不上时 [query] 是写的字：放进搜索里（终端 `app/models.rs` 把字放进列表的搜索），模型少、平时不露搜索框的也露出来；
 *   打 `/effort` 时 [effortOpen]：思考程度那几档直接展开（终端开的是思考程度的列表）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ModelSheet(
    s: OpenSession,
    onPick: (configId: String, value: String) -> Unit,
    onDismiss: () -> Unit,
    query: String = "",
    effortOpen: Boolean = false,
    onAddProvider: (() -> Unit)? = null,
) {
    val c = LocalLm.current
    val model = s.model ?: return
    val sheetState = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded))
    // 刚选的模型：核心回来的选项里它成了当前的那一个时，看它有没有思考程度（模型和档位在同一个回复里一起换）
    var picked by remember { mutableStateOf<String?>(null) }
    val close = picked != null && model.currentValue == picked && s.effort == null
    LaunchedEffect(close) {
        if (close) {
            sheetState.hide()
            onDismiss()
        }
    }
    // 带着搜索的字开的（筛过的列表）从头看
    val list = rememberLazyListState(initialFirstVisibleItemIndex = if (query.isNotEmpty()) 0 else (model.options.indexOfFirst { it.value == model.currentValue } - 1).coerceAtLeast(0))
    ModalBottomSheet(contentWindowInsets = { WindowFit.sheetInsets }, onDismissRequest = onDismiss, modifier = DialogTags, sheetState = sheetState) {
        // 头上的数：在筛的时候写对上的几个（终端 `/model` 框上边框的数是筛出来的，[Search.count]）
        val search = rememberTextFieldState(query)
        val typed = search.text.toString()
        val searching = Search.shown(model.options.size) || query.isNotEmpty()
        val shown = if (searching) Search.filter(model.options, typed) { listOf(it.name, it.value) } else model.options
        // 「未设置模型」（核心给的空值那一项）不算一个模型
        Text(
            stringResource(R.string.models) + "  " + Search.count(model.options.count { it.value.isNotEmpty() }, shown.count { it.value.isNotEmpty() }, typed),
            color = c.dim,
            style = SmallStyle,
            modifier = Modifier.padding(horizontal = 20.dp),
        )
        // 模型多于 8 个时上面有搜索框，按模型名（显示名、编号）筛（上面算好的 [shown]）。
        // 筛并排：最像的排在最前，打了字就回到顶上看它（列表开的时候停在当前的那个附近，不回去的话最像的那几个在上面看不见）
        LaunchedEffect(typed) { if (typed.isNotEmpty()) list.scrollToItem(0) }
        if (searching) {
            SearchField(
                search,
                stringResource(R.string.search_models),
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                tag = "model_search",
            )
        }
        // 矮窗口里面板整个只有两百多 dp：列表自己在剩下的高里滚，下面「思考程度」那一行先留出位置（不然它被列表挤到面板外面，够不着）；
        // 窗口高的时候列表照旧按内容高、最高 420dp（docs/02 第二十八节第 8 条）
        LazyColumn(Modifier.weight(1f, fill = false).heightIn(max = 420.dp).padding(top = 4.dp), state = list) {
            if (shown.isEmpty()) item { NoMatch() }
            items(shown, key = { it.value }) { o ->
                val current = o.value == model.currentValue
                PickRow(o.name, o.description, selected = current, enabled = true, tag = "model_${o.value}", query = typed) {
                    if (!current) {
                        picked = o.value
                        onPick(ConfigOption.MODEL, o.value)
                    }
                }
            }
        }
        // 一个能选的都没有（只有核心给的「未设置模型」：唯一的一家也删了）：换不了，给一步去添加供应商（同出错那一行的 [io.github.miyu_agent.litemiyu.ui.chat.ModelFix]）
        if (onAddProvider != null && NoModelFix.needsProvider(model)) {
            MenuRow(stringResource(R.string.add_provider), null, "sheet_add_provider", onClick = onAddProvider) { Icon(LmIcons.Plus, null, tint = c.accent) }
        }
        // 思考程度：一行，点开选（[EffortRow]，照 miyu-web 模型菜单）
        s.effort?.let { EffortRow(it, onPick, startOpen = effortOpen) }
        Spacer(Modifier.height(16.dp))
    }
}
