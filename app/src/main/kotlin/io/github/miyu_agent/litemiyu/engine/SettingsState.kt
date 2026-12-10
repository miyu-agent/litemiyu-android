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
    /**
     * 核心的模型这一层的版本（握手时的 `_meta.litemiyu.models`，不带的是 null）：1 起能手动加模型、改模型的资料、删手动加的；
     * 2 起手动加的模型和报上来的一起列、能选（docs/01 第六节），1 的时候报出过列表的那一家手动加的看不见。
     */
    val modelsVersion: Int? = null,
    /**
     * 核心删一家供应商、一个模型时自己连带清掉指着它的默认模型（握手的 `_meta.litemiyu.cleared`，docs/01 第三十三节），没有默认模型时也开得了、
     * 读得出会话（第三十四节）。旧核心是 false：应用自己清，没有默认时引人去选（[SettingsHub.remove]、对话页的「选择默认对话模型」）。
     */
    val coreClears: Boolean = false,
    /** 已有的供应商和默认模型（`providers/list`）；没取过是 null。 */
    val providers: ProviderList? = null,
    val catalog: CatalogLoad = CatalogLoad.Idle,
    /** 一般设置（`settings/list`）；没取过是 null。 */
    val items: List<SettingItem>? = null,
    /** `settings/list` 说配置文件读不懂的原因。 */
    val itemsBroken: String? = null,
    /** 被忽略的配置项（`settings/list` 的 `ignored`，一行一句，核心带 `ignored` 时才有；设置首页最下面红字列出来）。 */
    val ignored: List<String> = emptyList(),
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
    /** 核心带模型这一层。 */
    val models: Boolean get() = (modelsVersion ?: 0) >= 1

    /** 旧的模型这一层（1）：报出过列表的那一家，手动加的模型不列、选不到。 */
    val customHidden: Boolean get() = modelsVersion == 1

    /** 配置文件读不懂的原因（这时设置页只能看）。 */
    val broken: String? get() = providers?.broken ?: itemsBroken

    /**
     * 旧核心（没有能力号 `cleared`）、有能用的模型、只是没有默认的对话模型（删了默认模型所在的那一家）：这种核心开不了新会话、读不出用着被删的
     * 模型的旧会话（帮手一百四十实测），对话页给一步去选默认的对话模型。新核心没有默认也开得了、读得出（docs/01 第三十四节），总是 false。
     */
    val oldCoreNeedsDefault: Boolean get() = !coreClears && hasUsableModel && providers?.chat == null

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

    /** 模型这一层：加、改、删一个模型（不联网）。 */
    MODEL(false),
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
    /** 删掉了一家；[cleared] 是连带清掉的配置键（[Cleared]，核心回的或者旧核心时应用自己清的），没清的是空的。 */
    data class Removed(val id: String, val cleared: List<String> = emptyList()) : Note

    /** 存了自己的提示词；[reset] 为真是恢复成了内置的。 */
    data class PromptSaved(val reset: Boolean) : Note

    /**
     * 首次引导：加上、测试通过了（还没设默认的对话模型，由人接着选）。[tested] 是核心测试时用的模型编号（不带供应商），
     * 核心没给的是 null。
     */
    data class Connected(val provider: Provider, val tested: String?, val detail: String) : Note

    /**
     * 加上了、改好了一个模型（[added] 为真是加的）：[provider] 是核心回的改完的那一家。加的模型可能不在它的列表里（这一家报出过
     * 自己的模型列表时手动加的看不见，docs/01「手动加的模型什么时候看得见」），界面照 [visible] 告诉人。
     */
    data class ModelSaved(val provider: Provider, val model: String, val added: Boolean) : Note {
        val visible: Boolean get() = provider.models.any { it.id == model }
    }

    /** 删掉了一个手动加的模型；[cleared] 同 [Removed.cleared]。 */
    data class ModelRemoved(val provider: Provider, val model: String, val cleared: List<String> = emptyList()) : Note

    /**
     * 没成：[message] 是核心给人看的话。[cancelled] 是人取消的（不算出错，界面不必提示）。[field] 是核心说不对的那一格
     * （`data.field`，例如模型的 `window`），界面把话放在那一格下面。
     */
    data class Failed(
        val op: Op,
        val target: String?,
        val message: String,
        val cancelled: Boolean = false,
        val field: String? = null,
    ) : Note
}

/** 删除时连带清掉的配置键（`cleared`，docs/01 第三十三节），照核心回的先后。 */
object Cleared {
    const val CHAT = "models.chat"
    const val VISION = "models.vision"
    const val FLAGSHIP = "models.flagship"
    const val NORMAL = "models.normal"
    const val LITE = "models.lite"
}
