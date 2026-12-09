package io.github.miyu_agent.litemiyu.ui.chat

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListItemInfo
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.engine.ChatItem
import io.github.miyu_agent.litemiyu.ui.Motion
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm

/**
 * 往上翻时正文顶上钉着的那一句你说的话（终端 `ui/pinned.rs`，文档 `guide/interface.md`「往上滚动时……正文最上面会固定显示这句话的
 * 第一行，下面空一行」；miyu-web 没有这一样）：没在最底下、视口最上面那一段对应的你说的话已经整句滚到顶上那一条下面去了，顶上盖一行写
 * 那句话的第一行（左边一道竖线，竖线和字都是暗色，铺浅一档的底），下面空一截，点了跳回那句话。那句话还露着的、在最底下的不画。
 *
 * 浮在列表上面，不推正文、不碰列表的位置（列表的位置只归跟随器管）；出来、收起只淡入淡出。长回答停在开头时第一行上面让出它这么高
 * （[Follower.pinMarginPx]），不被它盖住。
 */
@Composable
fun PinnedSaid(items: List<ChatItem>, follower: Follower, onJump: (String) -> Unit, modifier: Modifier = Modifier) {
    val state = follower.state
    val heightPx = with(LocalDensity.current) { PINNED_DP.dp.toPx() }
    val now by rememberUpdatedState(items)
    // 滚动时每一帧都挑一次：两张表跟着列表变（[PinnedIndex]），每帧只看得见的那几行
    val index = remember { PinnedIndex() }
    val said by remember(follower) {
        derivedStateOf {
            if (!state.canScrollBackward) return@derivedStateOf null
            val info = state.layoutInfo
            val view = info.viewportEndOffset - info.viewportStartOffset - follower.extendPx
            PinnedPick.pick(now, info.visibleItemsInfo, view, follower.shown.floatValue, heightPx, index)
        }
    }
    // 量的时候（[MotionTrace]）记一行钉没钉：核对钉和不钉来回变的那一帧正文动没动（docs/02 第二十八节第 1 条）
    if (MotionTrace.on) LaunchedEffect(said?.key) { MotionTrace.log("PINNED ${said?.key?.takeLast(10)}") }
    val opened = LocalJustOpened.current.value
    val motion = Motion.on() && !opened
    AnimatedVisibility(
        visible = said != null,
        enter = fadeIn(Motion.spec(motion)),
        exit = fadeOut(Motion.spec(motion)),
        modifier = modifier,
    ) {
        // 收起时最后一刻还写着原来那一句
        val last = remember { arrayOfNulls<ChatItem.User>(1) }
        val u = said ?: last[0] ?: return@AnimatedVisibility
        last[0] = u
        PinnedRow(u) { onJump(u.key) }
    }
}

@Composable
private fun PinnedRow(u: ChatItem.User, onClick: () -> Unit) {
    val c = LocalLm.current
    val tc = tlColors()
    val first = remember(u.text) { u.text.lineSequence().firstOrNull { it.isNotBlank() }?.trim().orEmpty() }
    Column(Modifier.fillMaxWidth().testTag("pinned_said")) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .height(ROW_DP.dp)
                .background(c.panel)
                .clickable(onClickLabel = stringResource(R.string.jump_to), role = Role.Button, onClick = onClick)
                .padding(start = 16.dp, end = 16.dp),
        ) {
            Box(Modifier.width(2.dp).fillMaxHeight().padding(vertical = 7.dp).background(tc.faint))
            Text(
                first.ifEmpty { pluralStringResource(R.plurals.attach_count, u.images + u.files.size, u.images + u.files.size) },
                color = tc.soft,
                style = Tl.Base,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 10.dp),
            )
        }
        // 下面空一截（终端「下面空一行，正文从第三行露起」），照正文的底色
        Spacer(Modifier.fillMaxWidth().height((PINNED_DP - ROW_DP).dp).background(MaterialTheme.colorScheme.background))
    }
}

/** 钉着的那一条连下面空的一截一共多高（dp）：长回答停在开头时第一行上面也让出这么多（终端 `pinned::ROWS`）。 */
const val PINNED_DP = 42
private const val ROW_DP = 32

/** 挑钉哪一句（纯函数，测试用）。 */
internal object PinnedPick {
    /** 视口至少要有钉着的那一条的几倍高才钉。 */
    const val MIN_VIEW_COVERS = 3
    /**
     * [rows] 是列表看得见的几行（倒着排：offset 从视口下沿量到这一行的下沿），[view] 视口多高，[shown] 列表画的时候往下挪了多少，
     * [cover] 是顶上那一条盖住多高。视口最上面那一行（下沿在 [cover] 以下的最上面一行）往前最近的一句你说的话，整句都在 [cover] 以上的交回它；
     * 那一行本身就是你说的话、那句话的下沿还露在 [cover] 以下、找不到的交回 null。
     * 视口矮到不足 [MIN_VIEW_COVERS] 条那么高（横屏、分屏里键盘开着，docs/02 第二十八节第 1 条）也不钉：钉着的那一条会盖掉视口的一半，
     * 让给正文多露一两行。
     */
    /**
     * 长回答停在开头时第一行上面让出多少（[Follower.pinMarginPx]）：视口 [view] 高过钉着那一条 [cover] 的 [MIN_VIEW_COVERS] 倍才让 [cover]，
     * 矮到不钉时不让（不然停住的那段正文第一行落到视口外面）。
     */
    fun margin(view: Int, cover: Float): Float = if (view < cover * MIN_VIEW_COVERS) 0f else cover

    /** [index] 是这个列表上一次挑时用的表（[PinnedIndex]）：没变的列表不再建，变了的只补变了的那一截；不给的现建一份。 */
    fun pick(items: List<ChatItem>, rows: List<LazyListItemInfo>, view: Int, shown: Float, cover: Float, index: PinnedIndex = PinnedIndex()): ChatItem.User? {
        if (view < cover * MIN_VIEW_COVERS) return null
        val at = index.of(items)
        var top: Int? = null
        var topY = Float.MAX_VALUE
        val bottoms = HashMap<Int, Float>()
        for (r in rows) {
            val i = at.row(r.key) ?: continue
            val bottom = view - r.offset + shown
            val upper = bottom - r.size
            bottoms[i] = bottom
            if (bottom > cover && upper < topY) {
                topY = upper
                top = i
            }
        }
        val t = top ?: return null
        val u = at.userAtOrBefore(t).takeIf { it >= 0 } ?: return null
        if (u == t) return null
        val b = bottoms[u]
        if (b != null && b > cover) return null
        return items[u] as ChatItem.User
    }
}
