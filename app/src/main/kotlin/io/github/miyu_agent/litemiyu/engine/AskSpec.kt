package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.FormField
import org.json.JSONArray
import org.json.JSONObject

/**
 * 模型用 ask_user 问的一道题，照那一步的参数原样（`rawInput`：`questions[].{question, header, options[].{label, description,
 * preview}, multiSelect}`，同 Claude Code 的 AskUserQuestion）。核心问以前先报这一步的 tool_call（带参数），
 * elicitation/create 的表单里只有选项的字：选项的说明、文字画从这里补（[AskQuestions.fromForm]）。答完以后正文里的记录也照它（[AskRecords]）。
 */
data class AskedQuestion(
    val header: String?,
    val question: String,
    val options: List<AskedOption>,
    val multiple: Boolean,
)

data class AskedOption(val label: String, val description: String?, val preview: String?)

/**
 * 抽屉里的一道题。[field] 是表单的格子（qN），[other] 是「自己写」那一格（有选项的题才有，qN_other）。
 * [header] 是题头（核心放在格子的 title：有题头的是题头，没有的是问题），[question] 是问的话。
 */
data class AskQuestion(
    val field: String,
    val other: String?,
    val header: String,
    val question: String,
    val options: List<AskOption>,
    val multiple: Boolean,
) {
    /** 「确认」页、记录里这一道的短名：题头，没有的写问题（miyu-web `q.header || q.question`）。 */
    val label: String get() = header.ifBlank { question }
}

/**
 * 一个选项。[label] 是表单里的原字（交回去的就是它）；[shown] 是画出来的字：去掉了模型写的「(Recommended)」「（推荐）」，
 * 这时 [recommended] 为真，界面另画一个标记。
 */
data class AskOption(
    val label: String,
    val shown: String,
    val recommended: Boolean,
    val description: String?,
    val preview: String?,
)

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

    /**
     * 核心的表单（qN、qN_other，`crates/lm2/src/cli/acp/forms.rs`）拼回一道一道的题；[asked] 是同一个编号那一步的参数，有的话按
     * 题的先后、选项的字补上说明和文字画（对不上的不补）。
     */
    fun fromForm(fields: List<FormField>, asked: List<AskedQuestion>?): List<AskQuestion> {
        val names = fields.map { it.name }.toSet()
        val main = fields.filter { !it.name.endsWith("_other") || it.name.removeSuffix("_other") !in names }
        return main.mapIndexed { k, f ->
            val spec = asked?.getOrNull(k)
            val choices = f.choices.orEmpty()
            AskQuestion(
                field = f.name,
                other = "${f.name}_other".takeIf { it in names },
                header = spec?.header ?: f.title.orEmpty().takeIf { it != f.description }.orEmpty(),
                question = f.description ?: spec?.question ?: f.title.orEmpty(),
                options = choices.map { label ->
                    val o = spec?.options?.firstOrNull { it.label == label }
                    val (shown, rec) = recommended(label)
                    AskOption(label, shown, rec, o?.description, o?.preview)
                },
                multiple = f.type == "array",
            )
        }
    }

    /** 模型在选项的字里写的推荐：末尾的「(Recommended)」「（推荐）」这一类，去掉以后的字和有没有。 */
    fun recommended(label: String): Pair<String, Boolean> {
        val m = RECOMMENDED.find(label) ?: return label to false
        val rest = label.removeRange(m.range).trim()
        return if (rest.isEmpty()) label to false else rest to true
    }

    private val RECOMMENDED = Regex("""\s*[(（]\s*(recommended|推荐|建议)\s*[)）]\s*$""", RegexOption.IGNORE_CASE)
}
