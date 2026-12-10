package io.github.miyu_agent.litemiyu.engine

/**
 * 默认模型（`供应商/模型`）指着的东西删掉了没有。供应商的编号里没有 `/`（小写字母开头，字母、数字、`-`、`_`），模型名里可以有：
 * 第一个 `/` 前面就是供应商。模型分级那种写法（`@flagship`）不指着哪一家，不算。
 */
object StaleDefaults {
    /** [reference] 指着编号是 [provider] 的那一家。 */
    fun ofProvider(reference: String, provider: String): Boolean =
        !reference.startsWith("@") && reference.substringBefore('/', missingDelimiterValue = "") == provider
}
