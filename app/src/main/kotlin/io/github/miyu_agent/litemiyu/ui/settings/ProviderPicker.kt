package io.github.miyu_agent.litemiyu.ui.settings

import androidx.compose.foundation.text.input.rememberTextFieldState
import io.github.miyu_agent.litemiyu.engine.Search
import io.github.miyu_agent.litemiyu.ui.NoMatch
import io.github.miyu_agent.litemiyu.ui.SearchField

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.acp.Vendor
import io.github.miyu_agent.litemiyu.engine.CatalogLoad
import io.github.miyu_agent.litemiyu.engine.Op
import io.github.miyu_agent.litemiyu.engine.SettingsState

/** 添加哪一家：目录里的一家，或者自定义。 */
sealed interface NewChoice {
    data class FromCatalog(val vendor: Vendor) : NewChoice
    data object Custom : NewChoice
}

/**
 * 添加供应商的第一步（设置里、首次引导里共用）：核心的目录（`providers/catalog`）里常用的几家在前，下面「更多供应商…」展开全部
 * （可以搜），最下面「自定义…」。目录在取的时候是「正在取」，取不到时显示核心给的原因和「重试」，「自定义…」照样能选。
 * 核心说不支持的（`supported` 为假）只显示、点不了。[configured] 是已经加过的目录编号（后面写「已配置」）。
 */
@Composable
fun ProviderPicker(
    state: SettingsState,
    configured: Set<String>,
    onRetry: () -> Unit,
    onPick: (NewChoice) -> Unit,
    modifier: Modifier = Modifier,
    onSkip: (() -> Unit)? = null,
    header: LazyListScope.() -> Unit = {},
    /** 目录没取到时「重试」「跳过」画在这里；首次引导传 false，它们在页底那一排。 */
    inlineActions: Boolean = true,
) {
    var more by rememberSaveable { mutableStateOf(false) }
    // 人点开「更多供应商…」的次数：每点开一次把这一行滚到最上面，搜索框和全部的供应商接在它下面（在屏幕下半点开的，原来展开的
    // 东西全在屏幕外面，键盘一弹搜索框也在下半，结果在键盘底下）
    var opened by remember { mutableIntStateOf(0) }
    val list = rememberLazyListState()
    LaunchedEffect(opened) {
        if (opened == 0) return@LaunchedEffect
        list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == MORE_KEY }?.let { list.animateScrollToItem(it.index) }
    }
    val filter = rememberTextFieldState()
    val catalog = state.catalog
    val busy = state.busy?.op == Op.CATALOG
    LazyColumn(modifier.testTag("provider_picker"), state = list) {
        header()
        when (catalog) {
            CatalogLoad.Idle, CatalogLoad.Loading -> item { Working(stringResource(R.string.catalog_loading)) }
            is CatalogLoad.Failed -> item {
                Banner(catalog.message.ifEmpty { stringResource(R.string.catalog_failed) }, warn = true)
                // 首次引导里（[onSkip]）「跳过」和「重试」并排（项目主人：失败了要有重试和跳过）；「自定义…」照样在下面
                if (inlineActions) {
                    // 主要的「重试」在右，「跳过」在它左边（docs/02 第四节）
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                    ) {
                        if (onSkip != null) TextButton(onClick = onSkip, modifier = Modifier.heightIn(min = 48.dp).testTag("catalog_skip")) { Text(stringResource(R.string.skip)) }
                        BusyButton(stringResource(R.string.retry), busy = busy, enabled = true, tag = "catalog_retry", onClick = onRetry)
                    }
                }
            }
            is CatalogLoad.Loaded -> {
                item { SectionLabel(stringResource(R.string.featured_providers)) }
                items(catalog.catalog.featured, key = { "f_" + it.id }) { v -> VendorRow(v, v.id in configured, onPick) }
                item { SectionLabel(stringResource(R.string.other_providers)) }
                item(key = MORE_KEY) {
                    MenuRow(
                        stringResource(R.string.more_providers),
                        pluralText(R.plurals.provider_count, catalog.catalog.all.size),
                        "more_providers",
                        onClick = {
                            more = !more
                            if (more) opened++
                        },
                    )
                }
                if (more) {
                    item {
                        // 同别的列表上面的搜索框（「搜索会话」那一格）；筛法照终端目录的搜索（`settings/models/catalog.rs`：名字、编号，筛并排）
                        SearchField(
                            filter,
                            stringResource(R.string.search_providers),
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                            tag = "provider_search",
                            pinTop = true,
                        )
                    }
                    val shown = Search.filter(catalog.catalog.all, filter.text.toString()) { listOf(it.name, it.id) }
                    if (shown.isEmpty()) item { NoMatch() }
                    items(shown, key = { "a_" + it.id }) { v -> VendorRow(v, v.id in configured, onPick, query = filter.text.toString()) }
                }
            }
        }
        item {
            MenuRow(
                stringResource(R.string.custom_provider),
                stringResource(R.string.custom_provider_note),
                "custom_provider",
                onClick = { onPick(NewChoice.Custom) },
            ) { Chevron() }
        }
    }
}

/** 「更多供应商…」那一行在列表里的 key（点开时照它找到这一行、滚到最上面）。 */
private const val MORE_KEY = "more_providers"

@Composable
private fun VendorRow(v: Vendor, configured: Boolean, onPick: (NewChoice) -> Unit, query: String = "") {
    val note = when {
        !v.supported -> stringResource(R.string.vendor_unsupported)
        configured -> stringResource(R.string.vendor_configured)
        else -> null
    }
    MenuRow(
        v.name,
        note,
        "vendor_${v.id}",
        onClick = if (v.supported) ({ onPick(NewChoice.FromCatalog(v)) }) else null,
        query = query,
    ) { if (v.supported) Chevron() }
}
