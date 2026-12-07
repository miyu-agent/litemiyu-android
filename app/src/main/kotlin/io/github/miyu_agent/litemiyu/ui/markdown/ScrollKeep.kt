package io.github.miyu_agent.litemiyu.ui.markdown

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * 一条回答里的代码块、表格滚到哪儿了（横着的 [ScrollState]、竖着的 [LazyListState]），记在回答那一项上、不记在块自己里。
 *
 * 为什么：一块还在长的回答和长完了的回答不是同一棵组合（长的时候不包 SelectionContainer，长完了才包，见 `ui/chat/MessageList.kt`），
 * 正文出完的那一刻块被重新建，块自己记的滚动位置回到开头（帮手一百二十二实测：SCENE-HL1K，人滚到中间时这一轮结束）。
 * 滚动的状态放到不被重建的地方（回答那一项自己的 `remember`，[LocalScrollKeep] 交下来），新建出来的块照同一个名字取回。
 * 名字是块开头的一截字（代码是第一行、表格是表头），不是第几块：块里嵌的块（列表里的代码）没有稳定的序号，而开头一截在块已经长到能滚的时候不再变。
 * 同一项里两块开头一样的，滚动位置共用，只是这一点点不准，不会错乱。
 */
class ScrollKeep {
    private val horizontal = HashMap<String, ScrollState>()
    private val vertical = HashMap<String, LazyListState>()

    fun horizontal(key: String): ScrollState = horizontal.getOrPut(key) { ScrollState(0) }

    fun vertical(key: String): LazyListState = vertical.getOrPut(key) { LazyListState() }
}

/** 回答那一项交下来的 [ScrollKeep]；不在回答里的（命令的输出、详情里的代码）是 null，各块自己记。 */
val LocalScrollKeep = staticCompositionLocalOf<ScrollKeep?> { null }

/** 横着滚的位置：在回答里的照 [key] 取回上一次的，别处自己记。 */
@Composable
internal fun rememberKeptScroll(key: String): ScrollState {
    val keep = LocalScrollKeep.current
    return if (keep != null) keep.horizontal(key) else rememberScrollState()
}

/** 竖着滚的位置：同 [rememberKeptScroll]。 */
@Composable
internal fun rememberKeptList(key: String): LazyListState {
    val keep = LocalScrollKeep.current
    return if (keep != null) keep.vertical(key) else rememberLazyListState()
}

/** 块的名字：开头一行，最多 80 个字符（不拆表情）。 */
internal fun keepKey(kind: String, text: String): String {
    val line = text.substringBefore('\n')
    var end = minOf(line.length, 80)
    if (end in 1 until line.length && Character.isHighSurrogate(line[end - 1])) end--
    return kind + ":" + line.substring(0, end)
}
