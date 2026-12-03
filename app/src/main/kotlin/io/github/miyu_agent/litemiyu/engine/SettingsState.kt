package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.Catalog
import io.github.miyu_agent.litemiyu.acp.ConnectionTest
import io.github.miyu_agent.litemiyu.acp.PromptText
import io.github.miyu_agent.litemiyu.acp.Provider
import io.github.miyu_agent.litemiyu.acp.ProviderList
import io.github.miyu_agent.litemiyu.acp.SettingItem

/**
 * 设置页看的状态（[SettingsHub.state]）。里面只有核心回答的东西，没有任何密钥：密钥只在发请求的那一刻经过 [SettingsHub]，
 * 不进这里（[toString] 打出来也看不到）。
 */
data class SettingsState(
    /** 核心带不带设置扩展（握手时的 `_meta.litemiyu.settings`）；null 是核心还没握手。 */
    val supported: Boolean? = null,
    /** 已有的供应商和默认模型（`providers/list`）；没取过是 null。 */
    val providers: ProviderList? = null,
    val catalog: CatalogLoad = CatalogLoad.Idle,
    /** 一般设置（`settings/list`）；没取过是 null。 */
    val items: List<SettingItem>? = null,
    /** `settings/list` 说配置文件读不懂的原因。 */
    val itemsBroken: String? = null,
    val prompt: PromptText? = null,
    /** 在跑的操作；跑着的时候别的操作都不接（按钮显示「忙」）。 */
    val busy: Busy? = null,
    /** 核心拒绝的设置项：键 → 核心给人看的话。改对了或者恢复默认以后去掉。 */
    val rejected: Map<String, String> = emptyMap(),
    /** 上一个操作的结果（页面显示一次，看过调 [SettingsHub.clearNote]）。 */
    val note: Note? = null,
    /** 跑完了几个操作（不算只读的）：页面记下点按钮时的数，变大了就是这一次的操作跑完了（成没成看 [note]、[rejected]）。 */
    val opsDone: Int = 0,
) {
    /** 配置文件读不懂的原因（这时设置页只能看）。 */
    val broken: String? get() = providers?.broken ?: itemsBroken

    /** 有没有一家能用、并且有能选的模型（首次引导的判断，结论全来自核心）。 */
    val hasUsableModel: Boolean
        get() = providers?.providers.orEmpty().any { p -> p.usable && p.models.any { it.selectable } }
}

/** 供应商目录取到哪儿了。 */
sealed interface CatalogLoad {
    data object Idle : CatalogLoad
    data object Loading : CatalogLoad
    data class Loaded(val catalog: Catalog) : CatalogLoad

    /** 取不到：[message] 是核心给人看的话（目录不可用的原因，或者出错的话）。 */
    data class Failed(val message: String) : CatalogLoad
}

/** 设置页的操作。标了「联网」的可以取消。 */
enum class Op(val network: Boolean) {
    LOAD(false),
    CATALOG(true),
    ADD(true),
    UPDATE(true),
    REFRESH(true),
    TEST(true),
    REMOVE(false),
    DEFAULTS(false),
    SETTING(false),
    PROMPT(false),
}

/** 在跑的操作，[target] 是哪一家供应商、哪一项设置（有的话）。 */
data class Busy(val op: Op, val target: String?)

/** 一个操作的结果。 */
sealed interface Note {
    /** 加上了。[provider] 的 `modelsError` 不为空时：加上了，但是模型列表没取到。 */
    data class Added(val provider: Provider) : Note

    data class Updated(val provider: Provider) : Note
    data class Refreshed(val provider: Provider) : Note
    data class Tested(val id: String, val result: ConnectionTest) : Note
    data class Removed(val id: String) : Note

    /** 存了自己的提示词；[reset] 为真是恢复成了内置的。 */
    data class PromptSaved(val reset: Boolean) : Note

    /**
     * 首次引导：加上、测试通过了（还没设默认的对话模型，由人接着选）。[tested] 是核心测试时用的模型编号（不带供应商），
     * 核心没给的是 null。
     */
    data class Connected(val provider: Provider, val tested: String?, val detail: String) : Note

    /** 没成：[message] 是核心给人看的话。[cancelled] 是人取消的（不算出错，界面不必提示）。 */
    data class Failed(val op: Op, val target: String?, val message: String, val cancelled: Boolean = false) : Note
}
