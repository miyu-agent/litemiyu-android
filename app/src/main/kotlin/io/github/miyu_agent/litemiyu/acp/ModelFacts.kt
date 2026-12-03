package io.github.miyu_agent.litemiyu.acp

import org.json.JSONArray
import org.json.JSONObject

// 模型这一层（docs/01「四、模型这一层」，核心 AD-39 起）：`providers/list` 里每个模型多带的五格，`models/add`、`update` 的参数。

/**
 * 模型的一项资料。[own] 是你写了的值（没写的是 null），[inherited] 是不写时它是多少（不知道的是 null），[source] 是继承的值
 * 从哪来（`catalog`、`provider`、`default`，推不出的是 null），[sourceLabel] 是终端编辑窗里写的那几个字（照 `ui.language`），
 * [value] 是现在实际用的。[supported] 只有温度有：目录说这个模型不收温度时是假。
 */
data class Facet<T>(
    val value: T?,
    val own: T?,
    val inherited: T?,
    val source: String?,
    val sourceLabel: String?,
    val supported: Boolean = true,
) {
    /** 你写了（不是继承的）。 */
    val isOwn: Boolean get() = own != null

    companion object {
        fun <T> parse(o: JSONObject?, read: (JSONObject, String) -> T?): Facet<T>? {
            o ?: return null
            return Facet(
                value = read(o, "value"),
                own = read(o, "own"),
                inherited = read(o, "inherited"),
                source = o.str("source"),
                sourceLabel = o.str("sourceLabel"),
                supported = o.bool("supported") != false,
            )
        }
    }
}

/**
 * 一个模型的五项资料（核心不带模型这一层时是 null）。[inputs] 的值是 `text`、`image`、`pdf`、`audio`、`video` 里的几个；
 * [window]、[maxOutput] 是 token 数；[effort] 是 `efforts` 里的一档；[temperature] 是数。
 */
data class ModelFacts(
    val inputs: Facet<List<String>>,
    val window: Facet<Long>,
    val maxOutput: Facet<Long>,
    val effort: Facet<String>,
    val temperature: Facet<Double>,
) {
    companion object {
        /** 五格都在才算（核心 AD-39 起都给）；缺了的当旧的核心。 */
        fun parse(m: JSONObject): ModelFacts? = ModelFacts(
            inputs = Facet.parse(m.obj("inputs")) { o, k -> (o.opt(k) as? JSONArray)?.strings() } ?: return null,
            window = Facet.parse(m.obj("window")) { o, k -> o.long(k) } ?: return null,
            maxOutput = Facet.parse(m.obj("maxOutput")) { o, k -> o.long(k) } ?: return null,
            effort = Facet.parse(m.obj("effort")) { o, k -> o.str(k) } ?: return null,
            temperature = Facet.parse(m.obj("temperature")) { o, k -> (o.opt(k) as? Number)?.toDouble() } ?: return null,
        )

        /** 输入类型的先后（同终端的选项）。 */
        val INPUTS = listOf("text", "image", "pdf", "audio", "video")
    }
}

/**
 * `models/add`、`models/update` 的参数：[provider]、[model] 之外只发不是 [Patch.Keep] 的格子，[Patch.Clear] 发 null（恢复成继承的）。
 * [window]、[maxOutput] 照人填的字交（核心收 `128k`、`1m`、`128000`，填得不对由核心说）；[temperature] 也照人填的字交，是数的
 * 交数，不是数的原样交字，由核心回「请输入数字」。
 */
data class ModelChange(
    val provider: String,
    val model: String,
    val inputs: Patch<List<String>> = Patch.Keep,
    val window: Patch<String> = Patch.Keep,
    val maxOutput: Patch<String> = Patch.Keep,
    val effort: Patch<String> = Patch.Keep,
    val temperature: Patch<String> = Patch.Keep,
) {
    fun toJson(): JSONObject {
        val o = JSONObject().put("provider", provider).put("model", model)
        put(o, "inputs", inputs) { jsonArrayOf(it) }
        put(o, "window", window) { tokens(it) }
        put(o, "maxOutput", maxOutput) { tokens(it) }
        put(o, "effort", effort) { it }
        put(o, "temperature", temperature) { t -> t.trim().toDoubleOrNull()?.takeIf { it.isFinite() } ?: t.trim() }
        return o
    }

    /** 纯数字的交整数，别的（`128k`）交字。 */
    private fun tokens(text: String): Any = text.trim().toLongOrNull() ?: text.trim()
}
