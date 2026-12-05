package io.github.miyu_agent.litemiyu.ui.asking

/**
 * 提问的抽屉最高多少 dp（miyu-web `max_vh` 出厂 60%；手机竖屏上占屏幕的 [share]，键盘弹出来时照剩下的高度的 [shareWithKeyboard]，
 * 正在打字的那一行和抽屉都看得见）。
 *
 * 键盘越高抽屉的上限越低，键盘收到 0 时正好是没有键盘时的上限，中间连续、不回头：键盘很矮（快收完、只露一条候选栏）时剩下的高度的六成
 * 比屏幕的一半还高，原来照它算，键盘收的最后几帧抽屉先长到比终点高、键盘一没又缩回去（帮手一百 2026-12-06：机器忙时一帧比终点高
 * 77 像素，正文跟着先被顶上去、再落 64；日志 `AS … to=` 先是 1187、再是 1110）。所以有键盘时也不超过没有键盘时的上限。
 */
internal object DrawerHeight {
    fun max(screenDp: Float, keyboardDp: Float, share: Float, shareWithKeyboard: Float): Float {
        val plain = screenDp * share
        if (keyboardDp <= 0f) return plain
        return minOf(plain, (screenDp - keyboardDp) * shareWithKeyboard)
    }
}
