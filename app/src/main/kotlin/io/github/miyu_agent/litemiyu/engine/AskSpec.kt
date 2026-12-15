package io.github.miyu_agent.litemiyu.engine

import org.json.JSONArray
import org.json.JSONObject

/**
 * 模型用 ask_user 问的一道题，照那一步的参数原样（`rawInput`：`questions[].{question, header, options[].{label, description,
 * preview}, multiSelect}`，同 Claude Code 的 AskUserQuestion）。核心 027f0ce（clitools）起没有 ask_user 了，只有旧会话里还有这一步：
 * 载入时正文里那一条记录照它和结果的字写（[AskRecords]）。
 */
data class AskedQuestion(
    val header: String?,
    val question: String,
    val options: List<AskedOption>,
    val multiple: Boolean,
)

data class AskedOption(val label: String, val description: String?, val preview: String?)

object AskQuestions {
    /** 读 ask_user 的参数；读不懂、没有题的交回 null。 */
    fun fromRawInput(input: JSONObject?): List<AskedQuestion>? {
        val list = input?.opt("questions") as? JSONArray ?: return null
        val out = ArrayList<AskedQuestion>()
        for (k in 0 until list.length()) {
            val q = list.optJSONObject(k) ?: continue
            val options = (q.opt("options") as? JSONArray)?.let { arr ->
                (0 until arr.length()).mapNotNull { i ->
                    val o = arr.optJSONObject(i) ?: return@mapNotNull null
                    val label = o.opt("label") as? String ?: return@mapNotNull null
                    AskedOption(label, (o.opt("description") as? String)?.takeIf { it.isNotBlank() }, (o.opt("preview") as? String)?.takeIf { it.isNotBlank() })
                }
            }.orEmpty()
            out += AskedQuestion(
                header = (q.opt("header") as? String)?.takeIf { it.isNotBlank() },
                question = q.opt("question") as? String ?: "",
                options = options,
                multiple = q.opt("multiSelect") == true,
            )
        }
        return out.takeIf { it.isNotEmpty() }
    }

    /** 模型在选项的字里写的推荐：末尾的「(Recommended)」「（推荐）」这一类，去掉以后的字和有没有。 */
    fun recommended(label: String): Pair<String, Boolean> {
        val m = RECOMMENDED.find(label) ?: return label to false
        val rest = label.removeRange(m.range).trim()
        return if (rest.isEmpty()) label to false else rest to true
    }

    private val RECOMMENDED = Regex("""\s*[(（]\s*(recommended|推荐|建议)\s*[)）]\s*$""", RegexOption.IGNORE_CASE)
}
