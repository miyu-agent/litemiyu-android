package io.github.miyu_agent.litemiyu.ui.drawer

import android.content.Context
import android.text.format.DateUtils
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.acp.SessionInfo
import io.github.miyu_agent.litemiyu.engine.SessionActivity
import io.github.miyu_agent.litemiyu.engine.Times
import io.github.miyu_agent.litemiyu.ui.chat.SmallStyle
import io.github.miyu_agent.litemiyu.ui.markdown.BodyStyle
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm

/**
 * 抽屉里的一行：标记、标题、最后活动的时间；正在看的那个底色深一档、字粗。[armed]：点了菜单里的「删除」，这一行变成「再点一次删除」。
 * [picked] 不是 null 时在多选（照 miyu-web `sidebar.js` 的 `item` 多选那一支、`sidebar.css` 的 `.session-check`、`.is-selected`）：
 * 记号那一格换成勾选框（没勾的淡色方框，勾上的强调色），勾上的整行铺一层强调色的淡底；正在看的那一块底多选时不画（miyu-web
 * `placePill`），标题照别的行。在跑、在等你这些标记多选时被勾选框占了，不画（同 miyu-web）。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun SessionRow(
    s: SessionInfo,
    current: Boolean,
    activity: SessionActivity?,
    moving: Boolean,
    armed: Boolean,
    picked: Boolean?,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val c = LocalLm.current
    val untitled = stringResource(R.string.untitled)
    val currentLabel = stringResource(R.string.current_session)
    val context = LocalContext.current
    val active = current && picked == null
    val bg = when {
        armed -> c.removedBg
        picked == true -> c.accent.copy(alpha = PICKED_ALPHA)
        active -> c.panel
        else -> c.panel.copy(alpha = 0f)
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
            .heightIn(min = 56.dp)
            .clip(RoundedCornerShape(28.dp))
            .background(bg)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .semantics {
                if (current) contentDescription = currentLabel
                if (picked != null) selected = picked
            }
            .testTag("session_${s.sessionId}")
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        if (picked != null) {
            Box(Modifier.size(18.dp), contentAlignment = Alignment.Center) {
                Icon(
                    if (picked) DrawerIcons.SquareCheck else DrawerIcons.Square,
                    null,
                    tint = if (picked) c.accent else c.faint,
                    modifier = Modifier.size(17.dp).testTag(if (picked) "picked" else "unpicked"),
                )
            }
        } else {
            SessionMark(activity, moving, mail = s.mail > 0)
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            if (armed) {
                val ask = if (activity?.busy == true) R.string.delete_running_confirm else R.string.delete_confirm
                Text(stringResource(ask), color = c.error, style = BodyStyle, fontWeight = FontWeight.Medium)
                Text(s.title ?: untitled, color = c.dim, style = SmallStyle, maxLines = 1, overflow = TextOverflow.Ellipsis)
            } else {
                Text(
                    s.title ?: untitled,
                    color = c.text,
                    style = BodyStyle,
                    fontWeight = if (active) FontWeight.Bold else null,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val label = remember(s.updatedAt) { Times.parse(s.updatedAt)?.let { whenText(context, it) } }
                if (label != null) Text(label, color = c.dim, style = SmallStyle, maxLines = 1)
            }
        }
    }
}

/** 勾上的那一行的底：强调色 10%（miyu-web `.session-item.is-selected`）。 */
private const val PICKED_ALPHA = 0.10f

/** 最后活动的时间：一分钟以内写「刚才」（同终端），一天以内写「5 分钟前」这样的（系统的写法，跟着系统的语言），更早的写日期。 */
private fun whenText(context: Context, at: Long): String {
    val now = System.currentTimeMillis()
    return if (now - at in 0 until DateUtils.MINUTE_IN_MILLIS) {
        context.getString(R.string.just_now)
    } else if (now - at in 0 until DateUtils.DAY_IN_MILLIS) {
        DateUtils.getRelativeTimeSpanString(at, now, DateUtils.MINUTE_IN_MILLIS).toString()
    } else {
        DateUtils.formatDateTime(context, at, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH)
    }
}
