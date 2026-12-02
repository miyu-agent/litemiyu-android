package io.github.miyu_agent.litemiyu.acp

import org.json.JSONArray
import org.json.JSONObject

/**
 * 会话的一个配置项（规范的 SessionConfigOption）。核心在 session/new、load、resume、set_config_option 的回答里给整份：
 * 「模型」（id `model`，category `model`）和这个模型有档位时的「思考程度」（id `effort`，category `thought_level`，
 * 第一项 `default` 是「继承默认设置」），都是 select。
 */
sealed interface ConfigOption {
    val id: String
    val name: String
    val description: String?
    val category: String?
    val raw: JSONObject

    /** 下拉选一个。[options] 是摊平的（规范允许分组，分组的也摊平，组名记在 [SelectOption.group]）。 */
    data class Select(
        override val id: String,
        override val name: String,
        override val description: String?,
        override val category: String?,
        val currentValue: String,
        val options: List<SelectOption>,
        override val raw: JSONObject,
    ) : ConfigOption

    /** 开关（规范；核心不发）。 */
    data class Toggle(
        override val id: String,
        override val name: String,
        override val description: String?,
        override val category: String?,
        val currentValue: Boolean,
        override val raw: JSONObject,
    ) : ConfigOption

    /** 不认识的种类，或者缺了必需的格子。 */
    data class Unknown(
        override val id: String,
        override val name: String,
        override val description: String?,
        override val category: String?,
        val type: String?,
        override val raw: JSONObject,
    ) : ConfigOption

    companion object {
        const val MODEL = "model"
        const val EFFORT = "effort"
        const val CATEGORY_MODEL = "model"
        const val CATEGORY_THOUGHT_LEVEL = "thought_level"

        /** 「思考程度」里「继承默认设置」那一项的值。 */
        const val EFFORT_DEFAULT = "default"

        /** 读一整份。没有 id 的项跳过（没法回给核心）。 */
        fun parseList(a: JSONArray?): List<ConfigOption> = a?.objects()?.mapNotNull(::parse).orEmpty()

        fun parse(o: JSONObject): ConfigOption? {
            val id = o.str("id") ?: return null
            val name = o.str("name") ?: id
            val description = o.str("description")
            val category = o.str("category")
            val type = o.str("type")
            val unknown = Unknown(id, name, description, category, type, o)
            return when (type) {
                "select" -> {
                    val current = o.str("currentValue") ?: return unknown
                    val options = o.arr("options") ?: return unknown
                    Select(id, name, description, category, current, selectOptions(options), o)
                }
                "boolean" -> {
                    val current = o.bool("currentValue") ?: return unknown
                    Toggle(id, name, description, category, current, o)
                }
                else -> unknown
            }
        }

        private fun selectOptions(a: JSONArray): List<SelectOption> = a.objects().flatMap { item ->
            val grouped = item.arr("options")
            if (grouped != null) {
                val group = item.str("name") ?: item.str("group")
                grouped.objects().mapNotNull { SelectOption.parse(it, group) }
            } else {
                listOfNotNull(SelectOption.parse(item, null))
            }
        }
    }
}

/** 下拉里的一项。核心的「模型」一项：[value] 是 `供应商/模型`，[name] 是模型名，[description] 是供应商。 */
data class SelectOption(val value: String, val name: String, val description: String?, val group: String?) {
    companion object {
        fun parse(o: JSONObject, group: String?): SelectOption? {
            val value = o.str("value") ?: return null
            return SelectOption(value, o.str("name") ?: value, o.str("description"), group)
        }
    }
}
