package io.github.miyu_agent.litemiyu.ui.drawer

import io.github.miyu_agent.litemiyu.ui.Haptics
import androidx.compose.foundation.text.input.rememberTextFieldState
import io.github.miyu_agent.litemiyu.ui.SearchField
import io.github.miyu_agent.litemiyu.ui.NoMatch
import io.github.miyu_agent.litemiyu.engine.Search
import android.content.Context
import android.text.format.DateUtils
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.acp.SessionInfo
import io.github.miyu_agent.litemiyu.engine.Retitle
import io.github.miyu_agent.litemiyu.engine.SessionActivity
import io.github.miyu_agent.litemiyu.engine.Times
import io.github.miyu_agent.litemiyu.ui.LmIcons
import io.github.miyu_agent.litemiyu.ui.chat.SmallStyle
import io.github.miyu_agent.litemiyu.ui.markdown.BodyStyle
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm

/**
 * 会话抽屉（docs/02 第三节的 2、第十节）：最上面「新会话」，中间会话列表（标题、最后活动的时间，正在看的那个底色深一档、字粗），
 * 最下面「设置」。标题前面那一格是这个会话的标记（[SessionMark]：在等你、在跑、做完了没看，照 miyu-web 的侧边栏）。
 * 任何时候都能点一个会话切过去、点「新会话」（别的会话在跑也行）。长按一个会话出它的菜单（[SessionMenu]：复制会话编号、重命名、
 * 导出…、删除）；点「删除」那一行变成「再点一次删除」（在跑的是「再点一次停止并删除」），再点一下才删，点别处、换一个就不删。
 * [moving]：抽屉开着（转圈只在这时走表）。
 */
@Composable
fun SessionDrawer(
    sessions: List<SessionInfo>,
    current: String?,
    activity: Map<String, SessionActivity>,
    moving: Boolean,
    onNew: () -> Unit,
    onOpen: (SessionInfo) -> Unit,
    onDelete: (SessionInfo) -> Unit,
    onSettings: (() -> Unit)?,
    onCopyId: (SessionInfo) -> Unit = {},
    onRename: ((SessionInfo, Retitle) -> Unit)? = null,
    onExport: ((SessionInfo) -> Unit)? = null,
) {
    val c = LocalLm.current
    val haptics = Haptics.current()
    var armed by remember { mutableStateOf<String?>(null) }
    // 长按出菜单的那一个；在改名的那一个
    var menuFor by remember { mutableStateOf<String?>(null) }
    var renaming by remember { mutableStateOf<SessionInfo?>(null) }
    val search = rememberTextFieldState()
    val query = search.text.toString()
    // 改了搜索的字：「再点一次删除」的那一项不算了。
    LaunchedEffect(query) { armed = null }
    val untitled = stringResource(R.string.untitled)
    val searching = Search.shown(sessions.size)
    // 按标题筛（没有标题的按「新会话」）。会话少了、搜索框不显示时不筛。
    val shown = if (searching) Search.filter(sessions, query) { listOf(it.title ?: untitled) } else sessions
    renaming?.let { r ->
        // 没说过话的会话（核心列表里没有标题、也没有第一句话）没有可起的标题，不给「重新生成标题」
        RenameDialog(r.title, canRetitle = r.title != null, onDone = { how ->
            renaming = null
            onRename?.invoke(r, how)
        }, onDismiss = { renaming = null })
    }
    ModalDrawerSheet {
        Text(
            "LiteMiyu",
            color = c.accent,
            fontWeight = FontWeight.Bold,
            fontSize = 20.sp,
            modifier = Modifier.padding(start = 28.dp, top = 24.dp, bottom = 16.dp),
        )
        NavigationDrawerItem(
            label = { Text(stringResource(R.string.new_session)) },
            icon = { Icon(LmIcons.Plus, null) },
            selected = false,
            onClick = {
                armed = null
                onNew()
            },
            modifier = Modifier.padding(horizontal = 12.dp).testTag("new_session"),
        )
        Text(
            stringResource(R.string.sessions_header) + if (sessions.isEmpty()) "" else "  " + sessions.size,
            color = c.dim,
            style = SmallStyle,
            modifier = Modifier.padding(start = 28.dp, top = 12.dp, bottom = 4.dp),
        )
        if (searching) {
            SearchField(
                search,
                stringResource(R.string.search_sessions),
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                tag = "session_search",
                tapToFocus = true,
            )
        }
        // 最上面多了会话（新开的、刚有动静的排到最前）时回到顶上：不然列表照旧钉着原来那一行，新的、在跑的被挤到上面看不见
        val listState = rememberLazyListState()
        val top = shown.firstOrNull()?.sessionId
        LaunchedEffect(top) { listState.scrollToItem(0) }
        LazyColumn(Modifier.weight(1f).testTag("session_list"), state = listState) {
            if (sessions.isNotEmpty() && shown.isEmpty()) item { NoMatch() }
            if (sessions.isEmpty()) {
                item {
                    Text(
                        stringResource(R.string.no_sessions),
                        color = c.faint,
                        style = SmallStyle,
                        modifier = Modifier.padding(horizontal = 28.dp, vertical = 8.dp),
                    )
                }
            }
            items(shown, key = { it.sessionId }) { s ->
                Box {
                    SessionRow(
                        s,
                        current = s.sessionId == current,
                        activity = activity[s.sessionId],
                        moving = moving,
                        armed = armed == s.sessionId,
                        onClick = {
                            when (armed) {
                                s.sessionId -> {
                                    armed = null
                                    onDelete(s)
                                }
                                null -> onOpen(s)
                                else -> armed = null
                            }
                        },
                        onLongClick = {
                            haptics.longPress()
                            armed = null
                            menuFor = s.sessionId
                        },
                    )
                    // 长按的菜单（照 miyu-web 左栏会话的菜单）：「删除」照原来的样子让这一行变成「再点一次删除」。放在这一行的右端、下面
                    // （miyu-web `.session-menu`：`right: 4px; top: 100%`，下面放不下往上开），不盖住左边的标题：菜单靠着一根贴在右端、
                    // 和这一行一样高的细条开，往右放不下就右对齐到它
                    Box(Modifier.matchParentSize().padding(end = 16.dp), contentAlignment = Alignment.CenterEnd) {
                        Box(Modifier.fillMaxHeight().width(1.dp)) {
                            SessionMenu(
                                expanded = menuFor == s.sessionId,
                                onDismiss = { menuFor = null },
                                onCopyId = { onCopyId(s) },
                                onRename = onRename?.let { { renaming = s } },
                                onExport = onExport?.let { { it(s) } },
                                onDelete = { armed = s.sessionId },
                            )
                        }
                    }
                }
            }
        }
        if (onSettings != null) {
            HorizontalDivider(color = c.faint.copy(alpha = 0.4f))
            NavigationDrawerItem(
                label = { Text(stringResource(R.string.settings_title)) },
                icon = { Icon(LmIcons.Gear, null) },
                selected = false,
                onClick = {
                    armed = null
                    onSettings()
                },
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp).testTag("open_settings"),
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SessionRow(
    s: SessionInfo,
    current: Boolean,
    activity: SessionActivity?,
    moving: Boolean,
    armed: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val c = LocalLm.current
    val untitled = stringResource(R.string.untitled)
    val currentLabel = stringResource(R.string.current_session)
    val context = LocalContext.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
            .heightIn(min = 56.dp)
            .background(if (armed) c.removedBg else if (current) c.panel else c.panel.copy(alpha = 0f), RoundedCornerShape(28.dp))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .semantics { if (current) contentDescription = currentLabel }
            .testTag("session_${s.sessionId}")
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        SessionMark(activity, moving)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            if (armed) {
                val ask = if (activity?.running == true) R.string.delete_running_confirm else R.string.delete_confirm
                Text(stringResource(ask), color = c.error, style = BodyStyle, fontWeight = FontWeight.Medium)
                Text(s.title ?: untitled, color = c.dim, style = SmallStyle, maxLines = 1, overflow = TextOverflow.Ellipsis)
            } else {
                Text(
                    s.title ?: untitled,
                    color = c.text,
                    style = BodyStyle,
                    fontWeight = if (current) FontWeight.Bold else null,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val label = remember(s.updatedAt) { Times.parse(s.updatedAt)?.let { whenText(context, it) } }
                if (label != null) Text(label, color = c.dim, style = SmallStyle, maxLines = 1)
            }
        }
    }
}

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
