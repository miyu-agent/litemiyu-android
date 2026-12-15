package io.github.miyu_agent.litemiyu.acp

import org.json.JSONObject

// 设置扩展方法（docs/01-设置扩展方法.md，第 1 版）的参数和回答。字段名照约定；约定里没写、核心多给的格子留在 raw 里。

/**
 * 一个密钥的值。只在发给核心的那一刻取出来；[toString] 不带值，免得落进日志、异常的文字。
 */
class Secret(value: String) {
    internal val value: String = value

    override fun toString(): String = "Secret(***)"
}

/** 改一格的三种说法：不动（不发这一格）、清掉（发 null，恢复成不写）、换成 [value]。 */
sealed interface Patch<out T> {
    data object Keep : Patch<Nothing>
    data object Clear : Patch<Nothing>
    data class Set<T>(val value: T) : Patch<T>
}

/** 密钥的状态：none（没写）、secret（存在密钥文件里，取得到）、env（指向环境变量，取得到）、missing（写了引用但取不到）。 */
@JvmInline
value class KeyState(val wire: String) {
    companion object {
        val NONE = KeyState("none")
        val SECRET = KeyState("secret")
        val ENV = KeyState("env")
        val MISSING = KeyState("missing")
    }
}

/**
 * 一家供应商的一个模型。[custom] 表示只在配置里写着（手动添加的）。[facts] 是五项资料（docs/01「四、模型这一层」），
 * 核心不带模型这一层时是 null。
 */
data class ProviderModel(
    val id: String,
    val name: String,
    val selectable: Boolean,
    val images: Boolean,
    val efforts: List<String>,
    val custom: Boolean,
    val facts: ModelFacts? = null,
)

/**
 * 约定里的「供应商对象」。[driver]、[baseUrl] 是推出来的最终结果，推不出的是 null，这时 [usable] 是假、[reason] 写原因。
 * [modelsError] 只在 add、update、refresh 的回答里有：取模型列表失败的原因（供应商照样加上了）。
 */
data class Provider(
    val id: String,
    val name: String,
    val catalog: String?,
    val driver: String?,
    val baseUrl: String?,
    val key: KeyState,
    val usable: Boolean,
    val reason: String?,
    val models: List<ProviderModel>,
    val modelsFetchedAt: String?,
    val modelsError: String?,
    val raw: JSONObject,
    /**
     * 这一家报出过自己的模型列表（核心 AD-39 起的 `reported`）。为真时核心只列取回来的那些：手动添加的模型写进了配置，
     * 但不出现在列表里、也选不到（docs/01「手动加的模型什么时候看得见」）。
     */
    val reported: Boolean = false,
) {
    companion object {
        fun parse(o: JSONObject): Provider = Provider(
            id = need(o.str("id"), "id"),
            name = o.str("name") ?: o.str("id")!!,
            catalog = o.str("catalog"),
            driver = o.str("driver"),
            baseUrl = o.str("baseUrl"),
            key = KeyState(o.str("key") ?: "none"),
            usable = o.bool("usable") == true,
            reason = o.str("reason"),
            models = o.arr("models")?.objects()?.mapNotNull { m ->
                val id = m.str("id") ?: return@mapNotNull null
                ProviderModel(
                    id = id,
                    name = m.str("name") ?: id,
                    selectable = m.bool("selectable") == true,
                    images = m.bool("images") == true,
                    efforts = m.arr("efforts")?.strings().orEmpty(),
                    custom = m.bool("custom") == true,
                    facts = ModelFacts.parse(m),
                )
            }.orEmpty(),
            modelsFetchedAt = o.str("modelsFetchedAt"),
            modelsError = o.str("modelsError"),
            raw = o,
            reported = o.bool("reported") == true,
        )
    }
}

/** providers/list 的回答：已有的供应商、默认的对话模型和看图模型、配置文件读不懂的原因（读不懂时列表是空的）。 */
data class ProviderList(val providers: List<Provider>, val chat: String?, val vision: String?, val broken: String?)

/** 目录里的一家。[env] 是这一家惯用的密钥环境变量名。 */
data class Vendor(val id: String, val name: String, val supported: Boolean, val env: List<String>) {
    companion object {
        fun parse(o: JSONObject): Vendor? {
            val id = o.str("id") ?: return null
            return Vendor(id, o.str("name") ?: id, o.bool("supported") == true, o.arr("env")?.strings().orEmpty())
        }
    }
}

/** providers/catalog 的回答。取不到目录时 [available] 为假、两个列表空、[error] 是给人看的话。 */
data class Catalog(val available: Boolean, val featured: List<Vendor>, val all: List<Vendor>, val error: String?)

/** 添加一家：照目录（[FromCatalog]）或者自定义（[Custom]）。 */
sealed interface NewProvider {
    fun toJson(): JSONObject

    data class FromCatalog(val catalog: String, val key: Secret?) : NewProvider {
        override fun toJson(): JSONObject = jsonOf("catalog" to catalog, "key" to key?.value)
    }

    /** [key] 和 [keyEnv] 最多给一个。[id] 不给时由核心起。 */
    data class Custom(
        val baseUrl: String,
        val id: String? = null,
        val name: String? = null,
        val driver: String? = null,
        val key: Secret? = null,
        val keyEnv: String? = null,
    ) : NewProvider {
        override fun toJson(): JSONObject = JSONObject().put(
            "custom",
            jsonOf(
                "id" to id,
                "name" to name,
                "baseUrl" to baseUrl,
                "driver" to driver,
                "key" to key?.value,
                "keyEnv" to keyEnv,
            ),
        )
    }
}

/** 改一家：只发不是 [Patch.Keep] 的格子。 */
data class ProviderChange(
    val id: String,
    val name: Patch<String> = Patch.Keep,
    val baseUrl: Patch<String> = Patch.Keep,
    val driver: Patch<String> = Patch.Keep,
    val key: Patch<Secret> = Patch.Keep,
) {
    fun toJson(): JSONObject {
        val o = JSONObject().put("id", id)
        put(o, "name", name) { it }
        put(o, "baseUrl", baseUrl) { it }
        put(o, "driver", driver) { it }
        put(o, "key", key) { it.value }
        return o
    }
}

internal fun <T> put(o: JSONObject, key: String, patch: Patch<T>, wire: (T) -> Any) {
    when (patch) {
        Patch.Keep -> {}
        Patch.Clear -> o.put(key, JSONObject.NULL)
        is Patch.Set -> o.put(key, wire(patch.value))
    }
}

/** providers/test 的回答。[detail] 是给人看的一句话。 */
data class ConnectionTest(val ok: Boolean, val model: String?, val detail: String)

/** 默认的对话模型、看图模型（`供应商/模型`），没设的是 null。 */
data class DefaultModels(val chat: String?, val vision: String?)

/** 设置项的种类。 */
@JvmInline
value class SettingKind(val wire: String) {
    companion object {
        val BOOL = SettingKind("bool")
        val INT = SettingKind("int")
        val CHOICE = SettingKind("choice")
        val TEXT = SettingKind("text")
        val MULTILINE = SettingKind("multiline")

        /** 值是字符串（如 `30m`），[SettingItem.min]、[SettingItem.max] 是秒数。 */
        val DURATION = SettingKind("duration")
    }
}

/** 一个设置项。[value]、[default] 照种类是 Boolean、Long、String，没有的是 null。 */
data class SettingItem(
    val key: String,
    val group: String?,
    val groupLabel: String?,
    val label: String,
    val help: String?,
    val kind: SettingKind,
    val min: Long?,
    val max: Long?,
    val maxLength: Int?,
    val choices: List<SettingChoice>,
    val value: Any?,
    val default: Any?,
    val isDefault: Boolean,
    val raw: JSONObject,
) {
    companion object {
        fun parse(o: JSONObject): SettingItem? {
            val key = o.str("key") ?: return null
            return SettingItem(
                key = key,
                group = o.str("group"),
                groupLabel = o.str("groupLabel"),
                label = o.str("label") ?: key,
                help = o.str("help"),
                kind = SettingKind(o.str("kind") ?: ""),
                min = o.long("min"),
                max = o.long("max"),
                maxLength = o.int("maxLength"),
                choices = o.arr("choices")?.objects()?.mapNotNull { c ->
                    c.str("value")?.let { SettingChoice(it, c.str("label") ?: it) }
                }.orEmpty(),
                value = scalar(o.raw("value")),
                default = scalar(o.raw("default")),
                isDefault = o.bool("isDefault") == true,
                raw = o,
            )
        }

        /** 数字一律 Long（org.json 两种实现给的类型不一样）。 */
        private fun scalar(v: Any?): Any? = if (v is Number) v.toLong() else v
    }
}

data class SettingChoice(val value: String, val label: String)

/**
 * settings/list 的回答。配置文件读不懂时 [broken] 是原因。[ignored] 是被忽略的配置项，一行一句（同终端设置主菜单最下面那几行，核心带
 * `ignored` 能力号时才有，docs/01 第二十八节）；没有的、旧的核心是空表。
 */
data class SettingsList(val items: List<SettingItem>, val broken: String?, val ignored: List<String> = emptyList())

/** 提示词。[builtin] 为真表示用户没有自己的提示词文件，[text] 是内置的那一份。 */
data class PromptText(val text: String, val builtin: Boolean)

/**
 * 一个技能（`_litemiyu/skills/list`，docs/01 第二十一节）：[name] 是名字，[shown]、[summary] 照界面语言（核心挑好的），[source] 是
 * `builtin`（程序自带）、`bundled`（随应用带的）、`user`（人放的），[on] 开着没有。
 */
data class Skill(val name: String, val shown: String, val summary: String, val source: String, val on: Boolean) {
    /** 自带的（终端说明前面写「自带 · 」的两种）。 */
    val builtIn: Boolean get() = source == "builtin" || source == "bundled"

    companion object {
        fun parse(o: JSONObject): Skill? {
            val name = o.str("name") ?: return null
            return Skill(name, o.str("shown") ?: name, o.str("summary").orEmpty(), o.str("source").orEmpty(), o.bool("on") != false)
        }
    }
}

/**
 * 随应用带的工具里的一件（`_litemiyu/tools/list`，核心 AD-107）：[name] 是命令名（`web`），[shown]、[summary] 照界面语言（核心挑好的，
 * 不认得的件 [shown] 同名字、[summary] 是空的），[on] 开着没有（`features.<名字>`）。
 */
data class BundledTool(val name: String, val shown: String, val summary: String, val on: Boolean) {
    companion object {
        fun parse(o: JSONObject): BundledTool? {
            val name = o.str("name") ?: return null
            return BundledTool(name, o.str("shown") ?: name, o.str("summary").orEmpty(), o.bool("on") != false)
        }
    }
}

/** 技能的列表：[broken] 是读不成的，一行一句（字同终端技能页）。 */
data class SkillList(val skills: List<Skill>, val broken: List<String>)
