package io.github.miyu_agent.litemiyu.ui.chat

import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import io.github.miyu_agent.litemiyu.acp.CoreNotice
import io.github.miyu_agent.litemiyu.engine.FreezeNote
import io.github.miyu_agent.litemiyu.engine.OtherNote
import io.github.miyu_agent.litemiyu.platform.NotifyAccess
import io.github.miyu_agent.litemiyu.platform.UpdateOffer
import io.github.miyu_agent.litemiyu.ui.drawer.OtherBanner

/**
 * 输入框上面那一叠最上面的提示条（[ChatDock] 的 banner）：别的会话有事了（[other]）、核心给人看的提示（[notices]，一条一张）、
 * 被系统暂停过（[freeze]）、有新版（[update]，docs/02 第三十六节）、问通知（[notify]，等一轮结束的过渡停了再出来，[rememberSettled]）。每一条出来、收回去都是这一叠里
 * 同一个过渡（[Unfold]：高度从 0 长出来、收回 0，里面淡入淡出），收的那一段照它最后的样子画；同一时刻几条一起变的同一帧开始
 * （docs/02 第十一节第 20 条）。换了会话外面整叠重来，在的直接到位。
 */
@Composable
fun DockBanners(
    other: OtherNote?,
    onOpenOther: (OtherNote) -> Unit,
    onDismissOther: () -> Unit,
    notices: List<CoreNotice>,
    onDismissNotice: (CoreNotice) -> Unit,
    freeze: FreezeNote?,
    onFreezeHelp: () -> Unit,
    onDismissFreeze: () -> Unit,
    update: UpdateOffer?,
    onSkipUpdate: () -> Unit,
    onUnskipUpdate: () -> Unit,
    onCloseUpdate: () -> Unit,
    notify: NotifyAccess?,
) {
    val otherLast = lastShown(other != null, other)
    Unfold(other != null, "banner-other") { otherLast?.let { n -> OtherBanner(n, onOpen = { onOpenOther(n) }, onDismiss = onDismissOther) } }
    val cards = rememberDockRows<CoreNotice>()
    for (r in cards.update(notices) { it.key to it.text }) {
        key(r.key) {
            Unfold(r.visible, "banner-notice", grow = r.enter, onGone = { cards.gone(r.key) }) {
                CoreNoticeBanner(r.item, onDismiss = { if (r.visible) onDismissNotice(r.item) })
            }
        }
    }
    val freezeLast = lastShown(freeze != null, freeze)
    Unfold(freeze != null, "banner-freeze") { freezeLast?.let { f -> FreezeBanner(f, onHelp = onFreezeHelp, onDismiss = onDismissFreeze) } }
    val updateLast = lastShown(update != null, update)
    Unfold(update != null, "banner-update") { updateLast?.let { u -> UpdateBanner(u, onSkip = onSkipUpdate, onUnskip = onUnskipUpdate, onClose = onCloseUpdate) } }
    val ask = rememberSettled(notify != null)
    val notifyLast = lastShown(ask, notify)
    Unfold(ask, "banner-notify") { notifyLast?.let { NotifyBanner(it) } }
}
