package io.github.miyu_agent.litemiyu.ui.drawer

import android.content.Context
import android.text.format.DateUtils
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.miyu_agent.litemiyu.ui.onLine
import io.github.miyu_agent.litemiyu.ui.rememberLineSlot
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.acp.SessionInfo
import io.github.miyu_agent.litemiyu.engine.LoopView
import io.github.miyu_agent.litemiyu.engine.SessionActivity
import io.github.miyu_agent.litemiyu.engine.Times
import io.github.miyu_agent.litemiyu.ui.LmIcons
import io.github.miyu_agent.litemiyu.ui.Motion
import io.github.miyu_agent.litemiyu.ui.chat.SmallStyle
import io.github.miyu_agent.litemiyu.ui.markdown.BodyStyle
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm

/**
 * 抽屉里的一行（docs/02 第三节的 2）：一行里标题在左、占满剩下的宽、放不下截断加省略号；最后活动的时间在右端，不换行、不被标题挤掉
 * （照终端会话列表一行右端的「未打开 · 刚才」；miyu-web 一行里没有时间）。正在看的那个底色深一档、字粗。[now]：算「19 分钟前」
 * 用的现在的时刻（抽屉打开时、开着时每分钟给一次新的，[Ago]）。[armed]：点了菜单里的「删除」，标题换成红字「再点一次删除」，
 * 后面跟着淡色的标题，同样一行。
 *
 * 标题前面那一格（[Lead]）平常不留：在跑、在等你、做完了没看这些标记有的时候、多选时的勾选框，才让出一格，宽从 0 长到一格、标题跟着
 * 平滑让开（[Motion.spec]，同抽屉、面板的过渡；系统「移除动画」时直接到位），收回时同样缩回去，一轮开始、结束时这一行不跳。
 * [picked] 不是 null 时在多选（照 miyu-web `sidebar.js` 的 `item` 多选那一支、`sidebar.css` 的 `.session-check`、`.is-selected`）：
 * 那一格是勾选框（没勾的淡色方框，勾上的强调色），勾上的整行铺一层强调色的淡底；正在看的那一块底多选时不画（miyu-web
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
    now: Long,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    /** 在筛的字：标题里对上的字换成强调色加粗（[io.github.miyu_agent.litemiyu.ui.marked]）。 */
    query: String = "",
) {
    val c = LocalLm.current
    val currentLabel = stringResource(R.string.current_session)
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
            .heightIn(min = ROW_MIN)
            .clip(RoundedCornerShape(ROW_MIN / 2))
            .background(bg)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .semantics {
                if (current) contentDescription = currentLabel
                if (picked != null) selected = picked
            }
            .testTag("session_${s.sessionId}")
            .padding(horizontal = 16.dp, vertical = 6.dp),
    ) {
        LeadSlot(Lead.of(picked, activity, s.mail > 0), moving)
        // 标题和右端的时间照字的基线对齐；这一对在这一行里上下居中（直接放在外面那一行里照基线排的话，两样都贴着上沿）
        Row(Modifier.weight(1f)) { RowText(s, activity, armed, active, now, query) }
    }
}

/** 一行里的字：标题（或者「再点一次删除」接淡色的标题）和右端的时间（或者循环）。 */
@Composable
private fun RowScope.RowText(s: SessionInfo, activity: SessionActivity?, armed: Boolean, active: Boolean, now: Long, query: String) {
    val c = LocalLm.current
    val untitled = stringResource(R.string.untitled)
    val context = LocalContext.current
    // 标题、时间各段放进同一个定死的格子（[onLine]）：标题里有表情、全角字时这一行不变高、字不上下挪（docs/02 第四节）
    val slot = rememberLineSlot(TitleStyle)
    if (armed) {
        // 开着循环的也算在跑（删了循环跟着停）
        val ask = if (activity?.busy == true || activity?.looping == true) R.string.delete_running_confirm else R.string.delete_confirm
        Text(stringResource(ask), color = c.error, style = TitleStyle, fontWeight = FontWeight.Medium, maxLines = 1, softWrap = false, modifier = Modifier.alignByBaseline().onLine(slot))
        Text(
            s.title ?: untitled,
            color = c.dim,
            style = WhenStyle,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).alignByBaseline().onLine(slot).padding(start = GAP),
        )
        return
    }
    Text(
        io.github.miyu_agent.litemiyu.ui.marked(s.title ?: untitled, query),
        color = c.text,
        style = TitleStyle,
        fontWeight = if (active) FontWeight.Bold else null,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.weight(1f).alignByBaseline().onLine(slot).testTag("session_title"),
    )
    // 开着循环、挂着定时触发的（docs/02 第二十三节）：右端换成「◷ 循环 13:07」，到点会自己开一轮、自己花钱，一眼看得出；
    // 下一次的时刻比上一次活动的时间要紧，两样都放标题就剩不下几个字
    if (activity?.looping == true) {
        LoopMark(activity, now, Modifier.align(Alignment.CenterVertically).padding(start = GAP))
    } else {
        val locale = LocalConfiguration.current.locales[0]
        val label = remember(s.updatedAt, now, locale) { Times.parse(s.updatedAt)?.let { Ago.text(it, now, SystemWords(context)) } }
        if (label != null) {
            Text(label, color = c.dim, style = WhenStyle, maxLines = 1, softWrap = false, modifier = Modifier.alignByBaseline().onLine(slot).padding(start = GAP).testTag("session_when"))
        }
    }
}

/** 标题前面那一格里画什么：勾选框（多选时）、记号（有的时候），都没有是 null、不占地方。 */
internal sealed interface Lead {
    data class Check(val picked: Boolean) : Lead
    data class Mark(val activity: SessionActivity?, val mail: Boolean) : Lead

    companion object {
        fun of(picked: Boolean?, activity: SessionActivity?, mail: Boolean): Lead? = when {
            picked != null -> Check(picked)
            marked(activity, mail) -> Mark(activity, mail)
            else -> null
        }
    }
}

/**
 * 标题前面那一格：有东西时宽一格（[LEAD_W]，记号 18dp 加和标题之间的 10dp），没有时 0，宽度的变化走 [Motion.spec]。收回时照最后
 * 画的那样边缩边被裁掉（不先空了再缩）；勾选框和记号之间换（在跑的会话进出多选）淡入淡出，宽不变。
 */
@Composable
private fun LeadSlot(lead: Lead?, moving: Boolean) {
    val c = LocalLm.current
    val motion = Motion.on()
    // 收回、换的那一会儿还照最后画的那样画：两种各记着最后一份
    var lastCheck by remember { mutableStateOf<Lead.Check?>(null) }
    var lastMark by remember { mutableStateOf<Lead.Mark?>(null) }
    var lastKind by remember { mutableStateOf(lead is Lead.Check) }
    when (lead) {
        is Lead.Check -> { lastCheck = lead; lastKind = true }
        is Lead.Mark -> { lastMark = lead; lastKind = false }
        null -> Unit
    }
    val w by animateDpAsState(if (lead != null) LEAD_W else 0.dp, Motion.spec(motion), label = "lead")
    if (lead == null && w == 0.dp) return
    Box(Modifier.width(w).clipToBounds()) {
        Row(Modifier.wrapContentWidth(Alignment.Start, unbounded = true), verticalAlignment = Alignment.CenterVertically) {
            Crossfade(lastKind, animationSpec = Motion.spec(motion), label = "lead_kind") { check ->
                val k = lastCheck
                val m = lastMark
                when {
                    check && k != null -> Box(Modifier.size(MARK), contentAlignment = Alignment.Center) {
                        Icon(
                            if (k.picked) DrawerIcons.SquareCheck else DrawerIcons.Square,
                            null,
                            tint = if (k.picked) c.accent else c.faint,
                            modifier = Modifier.size(17.dp).testTag(if (k.picked) "picked" else "unpicked"),
                        )
                    }
                    !check && m != null -> SessionMark(m.activity, moving, mail = m.mail)
                    else -> Spacer(Modifier.size(MARK))
                }
            }
            Spacer(Modifier.width(GAP_LEAD))
        }
    }
}

/**
 * 标题、时间的字：一行的高照行高算、不随字形变（默认 `Trim.Both` 把上下的空裁掉，裁剩多高看用到的字体：中文、表情走后备字体，
 * 比纯英文高出四个像素，这样的行在这一行里就偏下一点，几行排在一起高低不齐）。
 */
private val TitleStyle = BodyStyle.copy(lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None))
private val WhenStyle = SmallStyle.copy(lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None))

/** 勾上的那一行的底：强调色 10%（miyu-web `.session-item.is-selected`）。 */
private const val PICKED_ALPHA = 0.10f

/** 一行最矮 48dp（触摸目标），一行字时就是这么高。 */
private val ROW_MIN = 48.dp

/** 记号、勾选框那一格，和它到标题的距离；合起来是让出的那一格的宽。 */
private val MARK = 18.dp
private val GAP_LEAD = 10.dp
private val LEAD_W = MARK + GAP_LEAD

/** 标题和右端的时间之间至少留的。 */
private val GAP = 12.dp

/** [Ago] 的三种写法：「刚才」照终端；「19 分钟前」「19 min. ago」系统的短写法；日期「12月4日」「Dec 4」。 */
private class SystemWords(private val context: Context) : Ago.Words {
    override fun justNow() = context.getString(R.string.just_now)
    override fun relative(at: Long, now: Long) =
        DateUtils.getRelativeTimeSpanString(at, now, DateUtils.MINUTE_IN_MILLIS, DateUtils.FORMAT_ABBREV_RELATIVE).toString()
    override fun date(at: Long) = DateUtils.formatDateTime(context, at, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH)
}

/** 会话列表上开着循环的那一格：记号加「循环 13:07」（时刻照输入框上面那一格的写法，[LoopView.at]），强调色。 */
@Composable
private fun LoopMark(a: SessionActivity, now: Long, modifier: Modifier = Modifier) {
    val c = LocalLm.current
    val name = stringResource(if (a.loopOnce) R.string.once_tag else R.string.loop_tag)
    val at = a.loopNext?.let { LoopView.at(it, now) }
    Row(verticalAlignment = Alignment.CenterVertically, modifier = modifier.testTag("session_loop")) {
        Icon(LmIcons.Clock, null, tint = c.accent, modifier = Modifier.size(12.dp))
        Text(if (at != null) "$name $at" else name, color = c.accent, style = SmallStyle, maxLines = 1, softWrap = false, modifier = Modifier.padding(start = 4.dp))
    }
}
