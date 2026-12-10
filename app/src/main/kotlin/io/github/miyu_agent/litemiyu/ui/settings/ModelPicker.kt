package io.github.miyu_agent.litemiyu.ui.settings

import androidx.compose.foundation.text.input.rememberTextFieldState
import io.github.miyu_agent.litemiyu.ui.SearchField
import io.github.miyu_agent.litemiyu.ui.marked
import androidx.compose.ui.text.buildAnnotatedString
import io.github.miyu_agent.litemiyu.ui.NoMatch
import io.github.miyu_agent.litemiyu.engine.Search
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.RadioButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.acp.Patch
import io.github.miyu_agent.litemiyu.acp.Provider
import io.github.miyu_agent.litemiyu.acp.ProviderModel
import io.github.miyu_agent.litemiyu.engine.Note
import io.github.miyu_agent.litemiyu.engine.OnboardingPlan
import io.github.miyu_agent.litemiyu.engine.Op
import io.github.miyu_agent.litemiyu.engine.SettingsHub
import io.github.miyu_agent.litemiyu.engine.SettingsState
import io.github.miyu_agent.litemiyu.ui.chat.SmallStyle
import io.github.miyu_agent.litemiyu.ui.markdown.BodyStyle
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm

/**
 * 选模型的一行（设置里选默认模型、首次引导和添加供应商以后选默认模型共用）：左边单选的圆点，名字，名字下面一行暗色的编号
 * （和名字一样时不写）或者别的说明（[note]），右边暗着写 [tags]（[modelTags]）。整行能点，高度不小于 56dp。
 */
@Composable
fun PickRow(
    name: String,
    detail: String?,
    selected: Boolean,
    enabled: Boolean,
    tag: String,
    note: String? = null,
    tags: List<String> = emptyList(),
    /** 在筛的字：名字、编号里对上的字换成强调色加粗（[marked]）。 */
    query: String = "",
    onPick: () -> Unit,
) {
    val c = LocalLm.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(enabled = enabled && !selected, role = Role.RadioButton, onClick = onPick)
            .testTag(tag)
            .padding(start = 4.dp, end = 16.dp),
    ) {
        RadioButton(selected = selected, onClick = null, enabled = enabled, modifier = Modifier.padding(horizontal = 12.dp))
        Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
            Text(
                marked(name, query),
                color = c.text,
                style = BodyStyle,
                fontWeight = if (selected) FontWeight.Medium else null,
                // 模型名长（opencode-go/deepseek-v4.1-flash），大字体下一行放不下：折成两行，不在一行里把尾巴省掉（尾巴最能分辨）
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            val second = buildAnnotatedString {
                detail?.let { append(marked(it, query, c.accent)) }
                if (detail != null && note != null) append(" · ")
                note?.let { append(it) }
            }
            if (second.isNotEmpty()) Text(second, color = c.dim, style = SmallStyle, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        // 「图」「自定义」（[modelTags]）：同供应商页，靠右暗着写
        if (tags.isNotEmpty()) Text(tags.joinToString(" · "), color = c.dim, style = SmallStyle, modifier = Modifier.padding(start = 8.dp))
    }
}

/**
 * 一家供应商的模型列表，单选（首次引导、添加供应商以后选默认模型）。[models] 已经排好（[io.github.miyu_agent.litemiyu.engine.OnboardingPlan.orderModels]）；
 * [tested] 那一个下面注明 [testedNote]。[header] 画在列表最上面，跟着一起滚。
 */
@Composable
fun ModelChoiceList(
    providerId: String,
    models: List<ProviderModel>,
    selected: String?,
    tested: String?,
    testedNote: String?,
    enabled: Boolean,
    onPick: (String) -> Unit,
    modifier: Modifier = Modifier,
    header: @Composable () -> Unit = {},
) {
    val search = rememberTextFieldState()
    val query = search.text.toString()
    val searching = Search.shown(models.size)
    val shown = if (searching) Search.filter(models, query) { listOf(it.name, it.id) } else models
    LazyColumn(modifier.testTag("model_choices")) {
        item { header() }
        if (searching) {
            item {
                SearchField(
                    search,
                    stringResource(R.string.search_models),
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    tag = "model_search",
                    pinTop = true,
                )
            }
            if (shown.isEmpty()) item { NoMatch() }
        }
        items(shown, key = { it.id }) { m ->
            PickRow(
                m.name,
                m.id.takeIf { it != m.name },
                selected = m.id == selected,
                enabled = enabled,
                tag = "pick_$providerId/${m.id}",
                note = testedNote?.takeIf { m.id == tested },
                tags = modelTags(m),
                query = query,
            ) { onPick(m.id) }
        }
    }
}

/**
 * 设置里加了一家以后、还没有默认的对话模型时问一句（docs/02 第七节第 5 条）：把这一家的哪个模型设成默认。不预选；选了点「设为默认」。
 * 设好了写一行结果。
 */
@Composable
fun AskDefaultModel(p: Provider, state: SettingsState, hub: SettingsHub, onDone: () -> Unit) {
    var picked by rememberSaveable(p.id) { mutableStateOf<String?>(null) }
    val chat = state.providers?.chat
    if (chat != null) {
        Outcome(stringResource(R.string.onb_pick_saved, chat), ok = true)
        // 设好了：这一页剩下的事只有「完成」，在右下角
        ActionRow(Modifier.padding(vertical = 4.dp)) {
            OutlinedButton(onClick = onDone, modifier = Modifier.heightIn(min = 48.dp).testTag("done")) { Text(stringResource(R.string.done)) }
        }
        return
    }
    val busy = state.busy
    SectionLabel(stringResource(R.string.ask_default_title))
    Hint(stringResource(R.string.ask_default_sub))
    val models = OnboardingPlan.orderModels(p.models, null)
    val search = rememberTextFieldState()
    val query = search.text.toString()
    val searching = Search.shown(models.size)
    val shown = if (searching) Search.filter(models, query) { listOf(it.name, it.id) } else models
    if (searching) {
        SearchField(
            search,
            stringResource(R.string.search_models),
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            tag = "model_search",
            pinTop = true,
        )
        if (shown.isEmpty()) NoMatch()
    }
    for (m in shown) {
        PickRow(m.name, m.id.takeIf { it != m.name }, picked == m.id, busy == null, "pick_${p.id}/${m.id}", tags = modelTags(m), query = query) {
            picked = m.id
        }
    }
    (state.note as? Note.Failed)?.takeIf { it.op == Op.DEFAULTS }?.let { Outcome(it.message, ok = false) }
    // 这一页一个右下角：「设为默认」在右；「完成」（不设、走了）只有字、在它左边
    ActionRow(Modifier.padding(vertical = 4.dp)) {
        TextButton(onClick = onDone, enabled = busy == null, modifier = Modifier.heightIn(min = 48.dp).testTag("done")) { Text(stringResource(R.string.done)) }
        BusyButton(
            stringResource(R.string.set_default),
            busy = busy?.op == Op.DEFAULTS,
            enabled = picked != null && busy == null,
            tag = "set_default",
        ) { picked?.let { hub.setDefaults(chat = Patch.Set("${p.id}/$it")) } }
    }
}
