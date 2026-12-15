package io.github.miyu_agent.litemiyu.ui

import androidx.compose.runtime.mutableStateListOf

/** 有哪些页。会话列表在抽屉里，不是一页。 */
sealed interface Page {
    data object Chat : Page

    /** 设置的主菜单。 */
    data object Settings : Page
    data object Providers : Page
    data object AddProvider : Page

    /** 一家供应商的详情。 */
    data class Provider(val id: String) : Page

    /** 一个模型的资料（[provider] 这一家的 [model]）。 */
    data class Model(val provider: String, val model: String) : Page

    /** 给 [provider] 这一家手动加一个模型。 */
    data class AddModel(val provider: String) : Page

    /** 选默认模型：[vision] 为真是看图模型。 */
    data class DefaultModel(val vision: Boolean) : Page
    data object General : Page
    data object Prompt : Page

    /** 技能：列表和开关（docs/02 第二十四节）。 */
    data object Skills : Page
    data object Tools : Page

    /** 预设：列表、设默认（docs/02 第三十节）；核心能编辑预设时另有新建，点一个进 [Preset]。 */
    data object Presets : Page

    /** 一个预设：各项的开关、改名、删除（编号是 [id]；核心 `presets` ≥ 3）。 */
    data class Preset(val id: String) : Page

    /** MCP 服务：列表和开关（docs/02 第三十节）。 */
    data object Mcp : Page

    /** 外观：配色来源、明暗。 */
    data object Appearance : Page
    data object About : Page
    data object Licenses : Page

    /** 一份许可证的原文。 */
    data class LicenseText(val which: Int) : Page
    data object Onboarding : Page

    /** 选新会话的工作目录。 */
    data object Folders : Page

    /** 文件访问（权限）。 */
    data object FileAccess : Page

    /** 帮助页「保持后台运行」。 */
    data object Background : Page

    /** Linux 环境（docs/03）。 */
    data object Linux : Page
}

/**
 * 「现在在哪一页」：一个很小的栈，返回键照它退（docs/02 第二节，不用导航库）。放在 Application 里（[io.github.miyu_agent
 * .litemiyu.LiteMiyuApp.navigator]），转屏、Activity 重建以后还在原来那一页。
 */
class Navigator {
    private val stack = mutableStateListOf<Page>(Page.Chat)

    val page: Page get() = stack.last()
    val canPop: Boolean get() = stack.size > 1

    /** 栈有几层（页面切换的过渡照它分前进、后退）。 */
    val depth: Int get() = stack.size

    fun push(page: Page) {
        stack.add(page)
    }

    /** 退一页；已经在最底下一页时交回 false（交给系统，退出应用）。 */
    fun pop(): Boolean {
        if (!canPop) return false
        stack.removeAt(stack.size - 1)
        return true
    }

    /** 栈里有没有 [page]（首次引导开着时，它上面还可能压着选目录之类的页）。 */
    fun has(page: Page): Boolean = page in stack

    /** 退回对话页。 */
    fun home() {
        while (stack.size > 1) stack.removeAt(stack.size - 1)
    }

    /** 把这一页换成 [page]（首次引导走完进设置之类）。 */
    fun replace(page: Page) {
        stack[stack.size - 1] = page
    }
}
