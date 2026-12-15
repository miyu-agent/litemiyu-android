package io.github.miyu_agent.litemiyu.acp

import org.json.JSONObject

/**
 * 设置扩展方法（docs/01-设置扩展方法.md，第 1 版）。核心在 initialize 的回答里声明了 [AgentCapabilities.settingsVersion]
 * 才能用；没声明的核心对这些方法回 -32601。
 *
 * 出错时抛 [SettingsException]（核心带了 `data.reason` 的），或者普通的 [RpcException]。标了「联网」的方法可能要等好几秒；
 * 取消调用它的协程会发 `$/cancel_request`。
 *
 * 密钥的值只在发出去的那一行里出现：这一层不记发出去的内容，[Secret] 的 toString 不带值，核心约定回答里不出现密钥。
 */
class SettingsApi internal constructor(private val client: AcpClient) {

    /** 能添加的供应商（可能联网：本地没有目录、或者 [refresh] 时先取目录）。取不到不算出错，[Catalog.available] 为假。 */
    suspend fun catalog(refresh: Boolean = false): Catalog = call("_litemiyu/providers/catalog", JSONObject().put("refresh", refresh)) {
        Catalog(
            available = it.bool("available") == true,
            featured = it.arr("featured")?.objects()?.mapNotNull(Vendor::parse).orEmpty(),
            all = it.arr("all")?.objects()?.mapNotNull(Vendor::parse).orEmpty(),
            error = it.str("error"),
        )
    }

    /** 配置里已有的供应商和两个默认模型。不联网。 */
    suspend fun providers(): ProviderList = call("_litemiyu/providers/list", JSONObject()) {
        ProviderList(
            providers = need(it.arr("providers"), "providers").objects().map(Provider::parse),
            chat = it.str("chat"),
            vision = it.str("vision"),
            broken = it.str("broken"),
        )
    }

    /** 添加一家（联网：加完取一次模型列表，最多等 10 秒；取不到的原因在 [Provider.modelsError]）。 */
    suspend fun add(provider: NewProvider): Provider = call("_litemiyu/providers/add", provider.toJson(), Provider::parse)

    /** 改一家给了的字段（联网，同 [add]）。 */
    suspend fun update(change: ProviderChange): Provider =
        call("_litemiyu/providers/update", change.toJson(), Provider::parse)

    /**
     * 删一家。[forgetKey] 为真、并且密钥没有被别家引用时，密钥也删掉。交回核心连带清掉的配置键（`cleared`，docs/01 第三十三节：能力号 `cleared`
     * 的核心删的时候连带清掉指着这一家的默认模型、模型分级）；什么都没清的、旧核心（回 `{}`）是空的。
     */
    suspend fun remove(id: String, forgetKey: Boolean): List<String> =
        call("_litemiyu/providers/remove", JSONObject().put("id", id).put("forgetKey", forgetKey)) { it.arr("cleared")?.strings().orEmpty() }

    /** 重新取这一家的模型列表（联网）。 */
    suspend fun refresh(id: String): Provider = call("_litemiyu/providers/refresh", JSONObject().put("id", id), Provider::parse)

    /** 测试连接（联网）。[model] 不给时由核心挑一个。 */
    suspend fun test(id: String, model: String? = null): ConnectionTest =
        call("_litemiyu/providers/test", JSONObject().put("id", id).put("model", model ?: JSONObject.NULL)) {
            ConnectionTest(it.bool("ok") == true, it.str("model"), it.str("detail").orEmpty())
        }

    /** 设、清默认模型（`供应商/模型`）；两个都是 [Patch.Keep] 就是只读。 */
    suspend fun defaultModels(chat: Patch<String> = Patch.Keep, vision: Patch<String> = Patch.Keep): DefaultModels {
        val params = JSONObject()
        put(params, "chat", chat) { it }
        put(params, "vision", vision) { it }
        return call("_litemiyu/models/default", params) { DefaultModels(it.str("chat"), it.str("vision")) }
    }

    /** 给 [ModelChange.provider] 手动加一个模型（同终端按 `n`），交回改完的那一家。不联网。 */
    suspend fun addModel(change: ModelChange): Provider = call("_litemiyu/models/add", change.toJson(), Provider::parse)

    /** 改一个模型给了的几项（[Patch.Clear] 是恢复成继承的），交回改完的那一家。不联网。 */
    suspend fun updateModel(change: ModelChange): Provider = call("_litemiyu/models/update", change.toJson(), Provider::parse)

    /**
     * 删一个手动加的模型（别的回 `not_custom`），交回改完的那一家和核心连带清掉的配置键（同 [remove]：能力号 `cleared` 的核心删的正好是默认模型、
     * 一档模型分级时带 `cleared`）。不联网。
     */
    suspend fun removeModel(provider: String, model: String): ModelRemoved =
        call("_litemiyu/models/remove", JSONObject().put("provider", provider).put("model", model)) {
            ModelRemoved(Provider.parse(it), it.arr("cleared")?.strings().orEmpty())
        }

    /** 应用里能改的一般设置。 */
    suspend fun list(): SettingsList = call("_litemiyu/settings/list", JSONObject()) {
        SettingsList(need(it.arr("items"), "items").objects().mapNotNull(SettingItem::parse), it.str("broken"), it.arr("ignored")?.strings().orEmpty())
    }

    /**
     * 改一项，交回改完的那一项。[value] 照种类给 Boolean、Int/Long、String（duration 是 `30m` 这样的字），
     * null 是恢复默认。
     */
    suspend fun set(key: String, value: Any?): SettingItem {
        require(value == null || value is Boolean || value is Int || value is Long || value is String) {
            "a setting value is a Boolean, Int, Long, String or null"
        }
        val params = JSONObject().put("key", key).put("value", value ?: JSONObject.NULL)
        return call("_litemiyu/settings/set", params) { need(SettingItem.parse(it), "key") }
    }

    /** 现在生效的提示词。 */
    suspend fun prompt(): PromptText = call("_litemiyu/prompt/get", JSONObject(), ::promptText)

    /** 存自己的提示词。 */
    suspend fun setPrompt(text: String): PromptText =
        call("_litemiyu/prompt/set", JSONObject().put("text", text), ::promptText)

    /** 恢复内置的提示词。 */
    suspend fun resetPrompt(): PromptText = call("_litemiyu/prompt/set", JSONObject().put("reset", true), ::promptText)

    /** 技能的列表（docs/01 第二十一节）：一个技能一项，读不成的一行一句在 [SkillList.broken]。 */
    suspend fun skills(): SkillList = call("_litemiyu/skills/list", JSONObject()) {
        SkillList(need(it.arr("skills"), "skills").objects().mapNotNull(Skill::parse), it.arr("broken")?.strings().orEmpty())
    }

    /** 开、关一个技能（写配置的 `features.skill-<名字>`），交回改完的那一项。全部会话的下一轮生效。 */
    suspend fun setSkill(name: String, on: Boolean): Skill =
        call("_litemiyu/skills/set", JSONObject().put("name", name).put("on", on)) { need(Skill.parse(need(it.obj("skill"), "skill")), "skill") }

    /** 随应用带的工具（核心 AD-107）：照名字排；应用没指目录的是空表。 */
    suspend fun tools(): List<BundledTool> = call("_litemiyu/tools/list", JSONObject()) {
        need(it.arr("tools"), "tools").objects().mapNotNull(BundledTool::parse)
    }

    /** 开、关随应用带的一件工具（写配置的 `features.<名字>`），交回改完的那一件。全部会话的下一轮生效。 */
    suspend fun setTool(name: String, on: Boolean): BundledTool =
        call("_litemiyu/tools/set", JSONObject().put("name", name).put("on", on)) { need(BundledTool.parse(need(it.obj("tool"), "tool")), "tool") }

    private fun promptText(o: JSONObject) = PromptText(need(o.str("text"), "text"), o.bool("builtin") == true)

    private suspend fun <T> call(method: String, params: JSONObject, read: (JSONObject) -> T): T {
        val result = try {
            client.call(method, params)
        } catch (e: RpcException) {
            throw SettingsException.from(e)
        }
        return decode(method) { read(resultObject(method, result)) }
    }
}

/** 删了一个模型：改完的那一家 [provider]，核心连带清掉的配置键 [cleared]（照 `models.chat`、`models.vision`、`models.flagship`… 的先后；没清的是空的）。 */
data class ModelRemoved(val provider: Provider, val cleared: List<String>)

/** 设置扩展方法的错误代号（`error.data.reason`）。不认识的是 [OTHER]，原文在 [SettingsException.reasonCode]。 */
enum class SettingsReason(val wire: String) {
    UNKNOWN_PROVIDER("unknown_provider"),
    ID_TAKEN("id_taken"),
    BAD_ID("bad_id"),
    BAD_URL("bad_url"),
    BAD_VALUE("bad_value"),
    NEED_KEY("need_key"),
    ENV_LIKE_KEY("env_like_key"),
    UNKNOWN_KEY("unknown_key"),
    CONFIG_BROKEN("config_broken"),
    NETWORK("network"),
    TIMEOUT("timeout"),
    HTTP("http"),
    CANCELLED("cancelled"),

    /** 模型这一层：这一家没有这个模型。 */
    UNKNOWN_MODEL("unknown_model"),

    /** 模型这一层：删的不是手动加的模型。 */
    NOT_CUSTOM("not_custom"),

    /** 预设：没有这个预设（开会话指定的、会话里换的）。 */
    UNKNOWN_PRESET("unknown_preset"),

    /** MCP：配置里没有这个服务。 */
    UNKNOWN_SERVER("unknown_server"),
    OTHER(""),
    ;

    companion object {
        fun of(code: String?): SettingsReason = entries.firstOrNull { it != OTHER && it.wire == code } ?: OTHER
    }
}

/**
 * 设置扩展方法回的错误：[reason] 是认得的代号（认不得的是 [SettingsReason.OTHER]，原文在 [reasonCode]），[field] 是哪一格
 * 不对，[status] 是 `http` 失败时的 HTTP 状态码。[message] 是核心给人看的话（按 ui.language 选的语言）。
 */
class SettingsException(
    code: Int,
    message: String,
    data: Any?,
    val reason: SettingsReason,
    val reasonCode: String?,
    val field: String?,
    val status: Int?,
) : RpcException(code, message, data) {
    companion object {
        fun from(e: RpcException): RpcException {
            val data = e.data as? JSONObject ?: return e
            val code = data.str("reason") ?: return e
            return SettingsException(
                e.code,
                e.message.orEmpty(),
                data,
                SettingsReason.of(code),
                code,
                data.str("field"),
                data.int("status"),
            )
        }
    }
}
