package io.github.miyu_agent.litemiyu.ui.asking

import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.engine.AskFlow
import io.github.miyu_agent.litemiyu.engine.AskMove
import io.github.miyu_agent.litemiyu.engine.AskQuestion
import io.github.miyu_agent.litemiyu.engine.AskState
import io.github.miyu_agent.litemiyu.engine.Pending
import io.github.miyu_agent.litemiyu.ui.LmIcons
import io.github.miyu_agent.litemiyu.ui.WindowFit
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm

/** 正在写哪一样：「输入其他答案」（没有选项的题也是它）、补充。 */
internal enum class Edit { OTHER, NOTE }

/** 抽屉里能做的事（[QuestionPage]、[NotesRow] 调）。 */
internal class AskActions(
    val pick: (Int) -> Unit,
    val edit: (Edit) -> Unit,
    val draft: (String, String) -> Unit,
    val saveOther: () -> Unit,
    val saveNote: () -> Unit,
)

/**
 * 提问的抽屉（照 miyu-web `packages/asking/drawer.js` 在触屏上的样子，走法在 [AskFlow]）：一次一道题；两道及以上顶上一行写这一道的短名
 * （答过的加 ✓）和 `‹ 1/3 ›`，左右滑也能换题；单选点一项就交这一道，多选勾好了点「提交」「下一题」；「输入其他答案」点了那一行变成框、
 * 这时才弹键盘。[onSubmit] 交表单的内容，[onCancel] 是「取消」（外面先问一句）。[editing] 由外面拿着：返回键先退出编辑。
 */
@Composable
internal fun QuestionDrawer(
    p: Pending.Question,
    editing: Edit?,
    onEditing: (Edit?) -> Unit,
    onSubmit: (Map<String, Any>) -> Unit,
    onCancel: () -> Unit,
) {
    val qs = p.questions
    var s by remember(p.id) { mutableStateOf(AskState.start(qs.size)) }
    // 正在写、还没保存的字（键 o0、n0 这样）：换题、退出编辑再回来都还在（miyu-web `drafts`，2026-11-26：写完再点一下那一行，字没了）。
    val drafts = remember(p.id) { mutableStateMapOf<String, String>() }
    val sep = stringResource(R.string.ask_answer_sep)
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val apply: (AskMove) -> Unit = { move ->
        s = move.state
        if (move.submit) onSubmit(AskFlow.content(qs, move.state))
    }
    val stopEditing: () -> Unit = {
        onEditing(null)
        focus.clearFocus()
        keyboard?.hide()
    }
    val actions = AskActions(
        pick = { i ->
            stopEditing()
            apply(AskFlow.pick(qs, s, i))
        },
        edit = { onEditing(it) },
        draft = { k, v -> drafts[k] = v },
        saveOther = {
            val t = s.tab
            stopEditing()
            apply(AskFlow.saveOther(qs, s, drafts.remove("o$t") ?: s.custom[t]))
        },
        saveNote = {
            val t = s.tab
            stopEditing()
            s = AskFlow.saveNote(s, drafts.remove("n$t") ?: s.notes[t])
        },
    )
    val review = AskFlow.onReview(qs, s)
    val q = qs.getOrNull(s.tab)
    val freeText = q != null && q.options.isEmpty()
    val goTo: (Int) -> Unit = { tab ->
        stopEditing()
        s = AskFlow.goTo(qs, s, tab)
    }
    val swipe = with(LocalDensity.current) { 56.dp.toPx() }
    val paged = AskFlow.hasReview(qs)
    // 矮窗口里键盘开着、正在写字时（「输入其他答案」「添加补充」、没有选项的题的框）抽屉里别的都让，只留写字的那一格和它右端的保存：
    // 键盘上面剩下的高连「取消」那一排都放不下（1080×900 的窗口约 76dp），框不能被盖住（docs/02 第二十八节第 3 条）。
    // 「输入其他答案」「补充」在写的时候就是这样（键盘被输入法自己收起来、还在写，抽屉也不变回去），没有选项的题的框等键盘出来才是
    val imeOpen = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    val compact = WindowFit.short() && q != null && !review && ((!freeText && editing != null) || (freeText && imeOpen))
    val primary = stringResource(if (paged) R.string.ask_next else R.string.ask_submit)
    val primaryButton: @Composable () -> Unit = {
        when {
            freeText -> PrimaryButton(primary, (drafts["o${s.tab}"] ?: s.custom[s.tab]).isNotBlank(), "ask_primary", actions.saveOther)
            editing == Edit.OTHER -> PrimaryButton(stringResource(R.string.ask_save), true, "ask_save", actions.saveOther)
            editing == Edit.NOTE -> PrimaryButton(stringResource(R.string.ask_save), true, "ask_save", actions.saveNote)
        }
    }
    DrawerFrame(
        modifier = if (paged) {
            Modifier.pointerInput(p.id) {
                var dx = 0f
                detectHorizontalDragGestures(
                    onDragStart = { dx = 0f },
                    onDragEnd = { if (dx <= -swipe) goTo(s.tab + 1) else if (dx >= swipe) goTo(s.tab - 1) },
                ) { _, amount -> dx += amount }
            }
        } else {
            Modifier
        },
        top = if (paged) ({ Pager(qs, s, sep, goTo) }) else null,
        head = if (!review && q != null) ({ QuestionHead(q.question) }) else null,
        foot = {
            QuietButton(stringResource(R.string.ask_cancel), "ask_cancel", onCancel)
            when {
                // 「确认」页的「提交」和别的页的按钮一样在右下角（miyu-web 放在正文里那几行下面；手机上别的页都在右下，2026-12-03 协调者定）
                review -> PrimaryButton(stringResource(R.string.ask_submit), true, "ask_submit") { apply(AskFlow.submitReview(s)) }
                q == null -> Unit
                // 没有选项的题：框一直在，「提交」「下一题」等于保存
                freeText || editing != null -> primaryButton()
                q.multiple -> PrimaryButton(primary, AskFlow.multiReady(qs, s), "ask_primary") { apply(AskFlow.submitMulti(qs, s)) }
            }
        },
        compact = compact,
    ) {
        if (review) {
            ReviewPage(qs, s, sep)
        } else if (q != null) {
            QuestionPage(q, s, drafts, editing, freeText, actions, compact, primaryButton)
        }
    }
}

/** 顶上一行：左边这一道的短名（答过的加 ✓，「确认」页空着），右边 `‹ 1/3 ›`（「确认」页写「‹ 确认 ›」），到头的箭头淡下去。 */
@Composable
private fun Pager(qs: List<AskQuestion>, s: AskState, sep: String, goTo: (Int) -> Unit) {
    val c = LocalLm.current
    val review = AskFlow.onReview(qs, s)
    val label = if (review) "" else qs[s.tab].label + if (AskFlow.answerOf(qs, s, s.tab, sep) != null) " ✓" else ""
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(start = 8.dp).testTag("ask_pager")) {
        Text(label, style = AskLook.Small, color = c.faint, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).testTag("ask_label"))
        Arrow(left = true, enabled = s.tab > 0, label = stringResource(R.string.ask_prev_page)) { goTo(s.tab - 1) }
        Text(
            if (review) stringResource(R.string.ask_review_tab) else stringResource(R.string.ask_page, s.tab + 1, qs.size),
            style = AskLook.Small,
            color = c.dim,
            modifier = Modifier.padding(horizontal = 2.dp).testTag("ask_page"),
        )
        Arrow(left = false, enabled = s.tab < qs.size, label = stringResource(R.string.ask_next_page)) { goTo(s.tab + 1) }
    }
}

@Composable
private fun Arrow(left: Boolean, enabled: Boolean, label: String, onClick: () -> Unit) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(40.dp)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label }
            .testTag(if (left) "ask_prev" else "ask_forward"),
    ) {
        Icon(
            LmIcons.Chevron,
            null,
            tint = LocalLm.current.dim,
            modifier = Modifier
                .size(18.dp)
                .alpha(if (enabled) 1f else 0.3f)
                .then(if (left) Modifier.rotate(180f) else Modifier),
        )
    }
}
