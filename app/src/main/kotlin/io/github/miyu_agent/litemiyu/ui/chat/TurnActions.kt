package io.github.miyu_agent.litemiyu.ui.chat

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.engine.ChatItem
import io.github.miyu_agent.litemiyu.ui.rememberCopier
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm

/**
 * 你说的话下面、一轮的脚注后面的按钮（miyu-web `said.js`，docs/02 第十二节）要的：能不能撤（[enabled]：核心能撤回、这个会话没在跑、
 * 没在撤；[undo]：核心能撤回），哪几句能编辑、哪一行脚注带「重做」，点了做什么。对话页照这一刻的会话给（[LocalTurnActions]）；
 * 核心不能撤回（旧的核心）只有复制。
 */
@Immutable
class TurnActions(
    val undo: Boolean,
    val enabled: Boolean,
    val editable: Set<String>,
    val redoFooter: String?,
    val onEdit: (ChatItem.User) -> Unit,
    val onRedo: () -> Unit,
)

val LocalTurnActions = compositionLocalOf<TurnActions?> { null }

/**
 * 编辑、重做以后那一句落回原位（miyu-web `follow.js` 的 `keep`）的口子：点了以前先交出那一句的 key。滚动和跟随由对话页的跟随器管，
 * 它合进来以前这里什么都不做（帮手三十七在重做）。
 */
fun interface KeepPlace {
    fun keep(key: String)
}

val LocalKeepPlace = compositionLocalOf { KeepPlace { } }

/** 你说的一句下面靠右的一排：复制（有字的）、编辑（能撤的）。手机上没有悬停，一直露着（miyu-web 触屏同样）。 */
@Composable
fun UserActions(item: ChatItem.User, modifier: Modifier = Modifier) {
    val actions = LocalTurnActions.current
    // 在跑、在撤的时候「编辑」不能点、看不见，但位置留着：发一句、一轮结束时旁边的「复制」不左右跳
    val edit = actions != null && actions.undo && item.key in actions.editable
    if (item.text.isEmpty() && !edit) return
    val copy = rememberCopier()
    val keep = LocalKeepPlace.current
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        if (item.text.isNotEmpty()) {
            ActionButton(StepIcons.Copy, stringResource(R.string.said_copy), "said_copy_${item.key}") { copy(item.text) }
        }
        if (edit) {
            val on = actions.enabled
            ActionButton(StepIcons.Edit, stringResource(R.string.said_edit), "said_edit_${item.key}", on, Modifier.alpha(if (on) 1f else 0f)) {
                keep.keep(item.key)
                actions.onEdit(item)
            }
        }
    }
}

/** 脚注后面的一排：复制这一轮的回答（有回答的）、重做（最新的一轮、能撤的时候）。交回占多宽（脚注的最后一行给它留地方）。 */
fun footerActionsWidth(copy: Boolean, redo: Boolean): Dp = (if (copy) ACTION_W else 0.dp) + (if (redo) ACTION_W else 0.dp)

@Composable
fun FooterActions(item: ChatItem.Footer, redo: Boolean, modifier: Modifier = Modifier) {
    val copy = rememberCopier()
    val actions = LocalTurnActions.current
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        if (item.answer.isNotEmpty()) {
            ActionButton(StepIcons.Copy, stringResource(R.string.copy_answer), "copy_${item.key}") { copy(item.answer) }
        }
        if (redo && actions != null) {
            ActionButton(StepIcons.Redo, stringResource(R.string.said_redo), "redo_${item.key}", onClick = actions.onRedo)
        }
    }
}

/** 这一轮带不带「重做」。 */
@Composable
fun redoHere(item: ChatItem.Footer): Boolean {
    val a = LocalTurnActions.current ?: return false
    return a.enabled && a.redoFooter == item.key
}

/** 一个图标按钮：16dp 的图标、暗色，点得到的地方 [ACTION_W]×[ACTION_H]（miyu-web 触屏 36×30）。 */
@Composable
private fun ActionButton(icon: ImageVector, desc: String, tag: String, enabled: Boolean = true, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(ACTION_W, ACTION_H)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = desc }
            .testTag(tag),
    ) {
        Icon(icon, null, tint = LocalLm.current.faint, modifier = Modifier.size(16.dp))
    }
}

private val ACTION_W = 36.dp
private val ACTION_H = 32.dp
