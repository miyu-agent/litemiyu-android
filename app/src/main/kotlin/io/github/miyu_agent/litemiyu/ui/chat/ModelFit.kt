package io.github.miyu_agent.litemiyu.ui.chat

/** 输入框第二行中间模型那一格的字：模型编号（只写最后一段，可能截过）、思考程度（没写的是 null）。 */
internal data class ModelChip(val name: String, val effort: String?)

/**
 * 模型那一格写成什么（docs/02 第二十节，项目主人 2026-12-04 定）：模型编号只写最后一段（`opencode-go/deepseek-v4.1-flash` 写
 * `deepseek-v4.1-flash`），后面「 · 思考程度」（[effort]：有可选的思考程度、并且不是默认那一档时界面才给）；供应商名不写。
 * 放不下 [room] 时先省思考程度，再把模型编号从末尾截掉加「…」（[clipEnd]，开头不出现省略号）。[measure] 量一段字多宽。
 */
internal fun modelChip(model: String, effort: String?, room: Int, measure: (String) -> Int): ModelChip {
    val name = model.substringAfterLast('/').ifEmpty { model }
    if (effort != null && measure(name + SEP + effort) <= room) return ModelChip(name, effort)
    return ModelChip(clipEnd(name, room, measure), null)
}
