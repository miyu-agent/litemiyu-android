package io.github.miyu_agent.litemiyu.ui.drawer

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.acp.SessionInfo
import io.github.miyu_agent.litemiyu.engine.Removal
import io.github.miyu_agent.litemiyu.engine.Retitle
import io.github.miyu_agent.litemiyu.engine.Search
import io.github.miyu_agent.litemiyu.engine.SessionActivity
import io.github.miyu_agent.litemiyu.ui.Haptics
import io.github.miyu_agent.litemiyu.ui.LmIcons
import io.github.miyu_agent.litemiyu.ui.Motion
import io.github.miyu_agent.litemiyu.ui.NoMatch
import io.github.miyu_agent.litemiyu.ui.SearchField
import io.github.miyu_agent.litemiyu.ui.WindowFit
import io.github.miyu_agent.litemiyu.ui.chat.SmallStyle
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.withFrameNanos
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 会话抽屉（docs/02 第三节的 2、第十节、第十七节）：最上面「新会话」，中间「会话」那一行（[SessionsHeader]）、搜索框、会话列表（[SessionRow]），
 * 最下面「设置」和换明暗的按钮（[SettingsRow]）。任何时候都能点一个会话切过去、点「新会话」（别的会话在跑也行）。
 *
 * 长按一个会话出它的菜单（[SessionMenu]：选择、复制会话编号、重命名、导出…、删除）；点「删除」那一行变成「再点一次删除」（在跑的是
 * 「再点一次停止并删除」），再点一下才删，点别处、换一个就不删。
 *
 * 多选（照 miyu-web `sidebar.js` 开头的说明、`model/select.js`，[Picking]）：「会话」那一行右边的按钮、长按菜单里的「选择」进多选。
 * 多选时每一行的记号那一格换成勾选框，点一行是勾上、去掉（不切会话），长按一行把上一次点的和它之间的都勾上（miyu-web 的 `Shift`
 * 点）；「会话」那一行写「已选 N 个」，右边全选（搜索框里有字时只选搜出来的）、删除、退出。返回键、「退出」出多选；抽屉关了再开
 * 不在多选里。点删除先问一句（[RemoveSessionsDialog]），确认了出多选、这几行一起淡出，Engine 一个一个删；没删成的回到列表上，
 * 弹一句原因（[RemovalFlashes]）。删得慢（在跑的要先停）时「会话」那一行写进度。
 *
 * [moving]：抽屉开着（转圈只在这时走表，「刚才」「19 分钟前」这时重算）。[removal]：正在删的一批（先不画）。[dark]：现在是不是深色（换明暗的按钮画哪个）。
 */
@Composable
fun SessionDrawer(
    sessions: List<SessionInfo>,
    current: String?,
    activity: Map<String, SessionActivity>,
    moving: Boolean,
    removal: Removal?,
    dark: Boolean,
    onNew: () -> Unit,
    onOpen: (SessionInfo) -> Unit,
    onDelete: (List<String>) -> Unit,
    onSettings: (() -> Unit)?,
    onToggleTheme: () -> Unit,
    onCopyId: (SessionInfo) -> Unit = {},
    onRename: ((SessionInfo, Retitle) -> Unit)? = null,
    onExport: ((SessionInfo) -> Unit)? = null,
) {
    val c = LocalLm.current
    val haptics = Haptics.current()
    val motion = Motion.on()
    val scope = rememberCoroutineScope()
    var armed by remember { mutableStateOf<String?>(null) }
    // 长按出菜单的那一个；在改名的那一个
    var menuFor by remember { mutableStateOf<String?>(null) }
    var renaming by remember { mutableStateOf<SessionInfo?>(null) }
    // 多选；点了删除、在问的那几个
    var picking by remember { mutableStateOf(Picking()) }
    var asking by remember { mutableStateOf<List<String>?>(null) }
    val search = rememberTextFieldState()
    val query = search.text.toString()
    // 改了搜索的字：「再点一次删除」的那一项不算了。
    LaunchedEffect(query) { armed = null }
    // 抽屉关上：不留在多选里，在问的也不问了
    LaunchedEffect(moving) {
        if (!moving) {
            picking = picking.exit()
            asking = null
        }
    }
    BackHandler(picking.on) { picking = picking.exit() }
    // 「刚才」「19 分钟前」照的现在的时刻（[Ago]）：抽屉打开（开始滑出）时取一次，开着时每分钟再取一次，只重算字、不向核心取列表；
    // 抽屉关着时这一段不跑。开着时列表换了（有会话刚有动静）也重取：不然刚有动静的那个比取的「现在」还晚，算成比现在晚、写成日期
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(moving, sessions) {
        while (moving) {
            now = System.currentTimeMillis()
            delay(Ago.TICK_MS)
        }
    }
    // 正在删的先不画（删不成的回来）；删得慢的「会话」那一行写进度（快的不写，免得一闪）
    val hidden = removal?.hidden.orEmpty()
    val listed = if (hidden.isEmpty()) sessions else sessions.filter { it.sessionId !in hidden }
    var slow by remember { mutableStateOf(false) }
    LaunchedEffect(removal != null) {
        slow = false
        if (removal != null) {
            delay(SLOW_MS)
            slow = true
        }
    }
    val untitled = stringResource(R.string.untitled)
    // 搜索框照整张表算（正在删的也算）：删的那一下搜索框不先没了、把下面的行顶上去，删完列表换了才收
    val searching = Search.shown(sessions.size)
    // 按标题筛（没有标题的按「未命名会话」），另比会话编号的最后 8 个字（短编号，终端 `session_list.rs`：标题、短编号，筛并排）。会话少了、
    // 搜索框不显示时不筛。
    val shown = if (searching) Search.filter(listed, query) { listOf(it.title ?: untitled, it.sessionId.takeLast(8)) } else listed
    // 别处删掉了的不再勾着
    val pick = remember(picking, listed) { picking.keep(listed.mapTo(HashSet()) { it.sessionId }) }
    renaming?.let { r ->
        RenameDialog(r.title, onDone = { how ->
            renaming = null
            onRename?.invoke(r, how)
        }, onDismiss = { renaming = null })
    }
    asking?.let { ids ->
        RemoveSessionsDialog(
            count = ids.size,
            busy = ids.count { activity[it]?.busy == true },
            onConfirm = {
                asking = null
                // 先出多选（勾选框换回原来的记号），这几行照换回来的样子画上一帧以后再开始删、淡出（miyu-web `removeAll`：多选当场退出，
                // 同时这几项开始收）；同一帧里一起变的话，拿掉的那几行是带着勾选框淡出去的
                picking = picking.exit()
                scope.launch {
                    withFrameNanos { }
                    withFrameNanos { }
                    onDelete(ids)
                }
            },
            onDismiss = { asking = null },
        )
    }
    // 头（标题、新会话、「会话」那一行、搜索）：矮窗口里跟着列表一起滚，列表不被挤成一行（docs/02 第二十八节）；底下设置那一行照旧留着
    val short = WindowFit.short()
    val head: @Composable () -> Unit = {
        Column {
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
            val r = removal
            SessionsHeader(
                label = when {
                    pick.on -> stringResource(R.string.drawer_selected, pick.ids.size)
                    r != null && slow -> stringResource(R.string.drawer_deleting, r.handled, r.ids.size)
                    // 在筛的时候写对上的几个（同终端会话列表上边框的数，[Search.count]）
                    else -> stringResource(R.string.sessions_header) + if (listed.isEmpty()) "" else "  " + Search.count(listed.size, shown.size, if (searching) query else "")
                },
                picking = pick.on,
                canPick = listed.isNotEmpty(),
                anyPicked = pick.ids.isNotEmpty(),
                onEnter = {
                    armed = null
                    menuFor = null
                    picking = Picking().enter()
                },
                onAll = {
                    haptics.tick()
                    picking = pick.all(shown.map { it.sessionId })
                },
                onDelete = { asking = listed.map { it.sessionId }.filter { it in pick.ids } },
                onExit = { picking = picking.exit() },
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
        }
    }
    ModalDrawerSheet {
        if (!short) head()
        // 最上面多了会话（新开的、刚有动静的排到最前）时回到顶上：不然列表照旧钉着原来那一行，新的、在跑的被挤到上面看不见
        val listState = rememberLazyListState()
        val top = shown.firstOrNull()?.sessionId
        // 转屏、分屏拖动让「矮不矮」变了也回到顶上：矮窗口里头是列表的第一项，列表认着第一行可见的那一项（照 key），头插进来以后
        // 原来的第一个会话还在顶上，头（新会话、「会话」那一行）被挤出去，打开抽屉看不见「新会话」
        LaunchedEffect(top, short) { listState.scrollToItem(0) }
        val order = shown.map { it.sessionId }
        // 删掉的几行一起淡出、下面的同时补上来，换了先后的滑过去（miyu-web `item-out` 0.26 秒、`slide`）；系统「移除动画」时直接到位
        val itemMotion: androidx.compose.foundation.lazy.LazyItemScope.() -> Modifier = {
            if (motion) {
                Modifier.animateItem(
                    fadeInSpec = tween(FADE_IN_MS),
                    placementSpec = tween(MOVE_MS, easing = FastOutSlowInEasing),
                    fadeOutSpec = tween(FADE_OUT_MS),
                )
            } else {
                Modifier.animateItem(fadeInSpec = null, placementSpec = null, fadeOutSpec = null)
            }
        }
        LazyColumn(Modifier.weight(1f).testTag("session_list"), state = listState) {
            if (short) item(key = "head") { head() }
            if (listed.isNotEmpty() && shown.isEmpty()) item(key = "no_match") { Box(itemMotion()) { NoMatch() } }
            if (listed.isEmpty()) {
                // 删光了的那一下：这一行和走掉的几行同时淡进来，不叠在没走完的字上
                item(key = "no_sessions") {
                    Text(
                        stringResource(R.string.no_sessions),
                        color = c.faint,
                        style = SmallStyle,
                        modifier = itemMotion().padding(horizontal = 28.dp, vertical = 8.dp),
                    )
                }
            }
            items(shown, key = { it.sessionId }) { s ->
                Box(itemMotion()) {
                    SessionRow(
                        s,
                        current = s.sessionId == current,
                        activity = activity[s.sessionId],
                        moving = moving,
                        armed = armed == s.sessionId,
                        picked = if (pick.on) s.sessionId in pick.ids else null,
                        now = now,
                        query = if (searching) query else "",
                        onClick = {
                            when {
                                pick.on -> {
                                    haptics.tick()
                                    picking = pick.toggle(s.sessionId)
                                }
                                armed == s.sessionId -> {
                                    armed = null
                                    onDelete(listOf(s.sessionId))
                                }
                                armed == null -> onOpen(s)
                                else -> armed = null
                            }
                        },
                        onLongClick = {
                            haptics.longPress()
                            if (pick.on) {
                                picking = pick.range(order, s.sessionId)
                            } else {
                                armed = null
                                menuFor = s.sessionId
                            }
                        },
                    )
                    // 长按的菜单（照 miyu-web 左栏会话的菜单）：「删除」照原来的样子让这一行变成「再点一次删除」。放在这一行的右端、下面
                    // （miyu-web `.session-menu`：`right: 4px; top: 100%`，下面放不下往上开），不盖住左边的标题：菜单靠着一根贴在右端、
                    // 和这一行一样高的细条开，往右放不下就右对齐到它
                    Box(Modifier.matchParentSize().padding(end = 16.dp), contentAlignment = Alignment.CenterEnd) {
                        Box(Modifier.fillMaxHeight().width(1.dp)) {
                            SessionMenu(
                                expanded = menuFor == s.sessionId && !pick.on,
                                onDismiss = { menuFor = null },
                                onSelect = { picking = Picking().enter(s.sessionId) },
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
            SettingsRow(
                dark = dark,
                onSettings = {
                    armed = null
                    onSettings()
                },
                onToggleTheme = {
                    haptics.tick()
                    onToggleTheme()
                },
            )
        }
    }
}

/** 删了多久以后「会话」那一行写进度（快的不写，免得一闪）。 */
private const val SLOW_MS = 400L

/** 列表上一行进来、走掉、换位置的时长（miyu-web `sidebar_move_ms` 240、`--motion-collapse` 0.26 秒里淡掉的那一截）。 */
private const val FADE_IN_MS = 240
private const val FADE_OUT_MS = 120
private const val MOVE_MS = 260
