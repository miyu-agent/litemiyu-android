package io.github.miyu_agent.litemiyu.ui

import androidx.compose.runtime.mutableStateListOf

/** 有哪些页。会话列表在抽屉里，不是一页；设置、首次引导由下一步加在这里。 */
sealed interface Page {
    data object Chat : Page
}

/** 「现在在哪一页」：一个很小的栈，返回键照它退（docs/02 第二节，不用导航库）。 */
class Navigator {
    private val stack = mutableStateListOf<Page>(Page.Chat)

    val page: Page get() = stack.last()
    val canPop: Boolean get() = stack.size > 1

    fun push(page: Page) {
        stack.add(page)
    }

    /** 退一页；已经在最底下一页时交回 false（交给系统，退出应用）。 */
    fun pop(): Boolean {
        if (!canPop) return false
        stack.removeAt(stack.size - 1)
        return true
    }
}
