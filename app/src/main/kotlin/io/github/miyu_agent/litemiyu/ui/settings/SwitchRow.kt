package io.github.miyu_agent.litemiyu.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.ui.chat.SmallStyle
import io.github.miyu_agent.litemiyu.ui.markdown.BodyStyle
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm

/**
 * 带开关的一行（预设页的一项、技能页、MCP 页共用）：名字和下面那一行小字摞在左边，开关（或「移除」、勾）[trailing] 竖着居中在右边，
 * 小字紧贴名字、不被开关的 48dp 撑开；小字很长时在左边折行，右边仍竖着居中。[onClick] 不是 null 时整行都能点（触摸范围整行）。
 * [tag] 是整行的测试标记，[belowTag] 是小字的。[stateDescription] 给读屏（没有开关、只画勾的行用）。
 */
@Composable
internal fun SwitchRow(
    tag: String,
    title: String,
    titleColor: Color,
    below: AnnotatedString,
    busy: Boolean,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    belowTag: String? = null,
    stateDescription: String? = null,
    trailing: @Composable () -> Unit,
) {
    val c = LocalLm.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .then(if (stateDescription != null) Modifier.semantics { this.stateDescription = stateDescription } else Modifier)
            .testTag(tag)
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = titleColor, style = BodyStyle, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (below.isNotEmpty()) {
                Text(below, color = c.dim, style = SmallStyle, modifier = Modifier.padding(top = 2.dp).then(if (belowTag != null) Modifier.testTag(belowTag) else Modifier))
            }
            if (busy) Text(stringResource(R.string.saving), color = c.dim, style = SmallStyle)
        }
        trailing()
    }
}
