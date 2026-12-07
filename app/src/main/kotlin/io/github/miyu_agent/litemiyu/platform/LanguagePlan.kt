package io.github.miyu_agent.litemiyu.platform

/**
 * 应用的语言变了以后核心的字什么时候跟上（docs/02 第二十六节；不碰 Android，JVM 测试守着，[LanguageSync] 用它）。
 *
 * 核心只在起来的那一刻定说哪种语言（它的 `ui.language`；是「跟随系统」时照起它时给的 `LANG`），之后不换。所以光把新的语言写进核心的
 * 配置不够，还要在核心闲着的时候重起它。这一份记着正在跑的这个核心说的是哪种语言（每连上一次，第一次读到配置时算），和应用现在要的
 * 不一样时：配置不一样的写（[check] 交回要写的值）；写好了（再读到的配置对上了）、核心闲着、人在对话页上时重起（[ready]、[relaunched]）。
 *
 * 不会一直重起：同一种语言只为它重起一次（重起以后核心说的还是旧的：写不进去、核心不认），换成别的语言、换回核心正在说的语言以后才再算；
 * 写配置在同一个核心上同一个值只写一次（核心拒了不再写，也不重起）。
 */
class LanguagePlan {
    /** 正在跑的这个核心说的语言（标签：`zh-Hans`、`en`……）；这一次连上以后还没读过配置是 null。 */
    var spoken: String? = null
        private set

    /** 要重起成这种语言（在等写好、等核心闲下来）；不用重起是 null。 */
    var wanted: String? = null
        private set

    /** 配置里还不是应用要的值（写了还没读到、写不进去）：这时不重起，重起了也还是旧的。 */
    private var unwritten = false

    /** 这个核心上已经写过的值（不管成没成，同一个值不再写）。 */
    private var wrote: String? = null

    /** 已经为这种语言重起过一次。 */
    private var tried: String? = null

    /** 核心（重新）连上了：它说什么语言、写过什么，重新算。 */
    fun connected() {
        spoken = null
        wanted = null
        unwritten = false
        wrote = null
    }

    /**
     * 读到核心的 `ui.language` 一次：[value] 是配置里的值，没写过的是 [default]。[launchLang] 是起这个核心时给的 `LANG`，[appTags] 是应用
     * 自己选的语言（空的是跟随系统），[systemLang] 是现在起核心会给的 `LANG`。[busy] 为真时设置那边正有一个操作在跑（这时写会被丢掉，
     * 等它完了再查）。[core] 是这个核心在握手里声明的语言（没声明是 null，照现在的核心算），[choices] 是 `ui.language` 的选项，
     * [declared] 是核心在握手里说的这一次用哪种（没说是 null，照配置和 `LANG` 推）。交回现在要写进配置的值，不用写、不能写是 null；
     * 要不要重起看 [wanted] 和 [ready]。
     */
    fun check(
        value: Any?,
        default: Any?,
        launchLang: String?,
        appTags: String?,
        systemLang: String,
        busy: Boolean = false,
        core: Collection<String>? = null,
        choices: Collection<String> = emptyList(),
        declared: String? = null,
    ): String? {
        val now = spoken ?: (LanguageTable.normalize(declared) ?: LanguageRule.spoken(value ?: default, launchLang, core)).also { spoken = it }
        val want = LanguageRule.coreValue(appTags, core, choices)
        val target = LanguageRule.spoken(want, systemLang, core)
        // 回到核心正在说的语言：上一次为别的语言重起过的不再算数，以后再换过去照常重起
        if (target == now) tried = null
        wanted = target.takeIf { it != now && it != tried }
        unwritten = LanguageRule.needsWrite(value, default, want)
        if (!unwritten || busy || wrote == want) return null
        wrote = want
        return want
    }

    /** 现在能不能重起：有要重起的、配置已经是要的值、人在对话页上（[onChat]）、设置那边没有在跑的操作（[busy]）。核心闲不闲由 Engine 自己再看。 */
    fun ready(onChat: Boolean, busy: Boolean): Boolean = wanted != null && !unwritten && onChat && !busy

    /** 为 [wanted] 重起了：记下来，重起以后核心说的还不是它也不再为它重起。 */
    fun relaunched() {
        tried = wanted
        wanted = null
    }
}
