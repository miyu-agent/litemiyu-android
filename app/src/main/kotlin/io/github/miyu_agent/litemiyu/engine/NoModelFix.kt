package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.ConfigOption

/**
 * 发话报「没有可用的模型」（核心的分类 `no_model`；没有默认模型的会话没换模型就发话，docs/01 第三十四节）以后给人的那一步：照终端
 * 「请用 /model 换一个」，能换的开换模型的面板；会话的模型那一项里除了「未设置模型」（值是空的）一个能选的都没有（唯一的一家也删了），
 * 换不了，那一步是去添加供应商。
 */
object NoModelFix {
    /** 核心说没有可用的模型时 `data.class` 的值。 */
    const val CLASS = "no_model"

    /** 这一轮是不是以「没有可用的模型」结束的。 */
    fun applies(outcome: TurnOutcome?): Boolean = (outcome as? TurnOutcome.Failed)?.errorClass == CLASS

    /** 会话的模型还是「未设置模型」（核心给的空值那一项；没有模型那一项的也算）。 */
    fun unset(model: ConfigOption.Select?): Boolean = model == null || model.currentValue.isEmpty()

    /** 换不了模型、得先添加供应商：模型那一项没有，或者里面只有「未设置模型」（值是空的那一项）。 */
    fun needsProvider(model: ConfigOption.Select?): Boolean = model == null || model.options.none { it.value.isNotEmpty() }
}
