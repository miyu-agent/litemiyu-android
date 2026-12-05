package io.github.miyu_agent.litemiyu.ui.chat

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import io.github.miyu_agent.litemiyu.engine.ChatItem
import io.github.miyu_agent.litemiyu.engine.Step
import io.github.miyu_agent.litemiyu.engine.StepKind

/** 正在想的那一步（[stepId]）现在的字。 */
@Immutable
data class GrowingThought(val stepId: String, val text: String)

/**
 * 在进行的一段里正在想的那一步的最新的字（[MessageList] 里画在进行的一段时提供）。只有读它的那一小块（窥视、点开着的全文）跟着字重组，
 * 这一段、打头那一行、那一步那一行都不跟着重组（[SteadySteps]）。
 */
val LocalGrowingThought = compositionLocalOf<GrowingThought?> { null }

/** 这一步现在的字：正在想的那一步读 [LocalGrowingThought]，别的照 [Step.text]。读了它的那一块会跟着新字重组。 */
@Composable
fun liveText(step: Step): String = LocalGrowingThought.current?.takeIf { it.stepId == step.id }?.text ?: step.text

/**
 * 在进行的一段，每一拍拿到的样子里如果只有正在想的那一步的字变长了，交回上一次的同一个对象（那一步的字停在上一次的），新字另外经
 * [LocalGrowingThought] 交给窥视和全文：这一段、打头那一行、那一步那一行都不重组（帮手八十九：原来每一拍这几层都重组一遍，
 * 界面线程比只等命令时多一倍）。别的变化（新来一步、一步做完、字从没有到有）交回新的。
 */
internal class SteadySteps {
    private var last: ChatItem.Steps? = null

    fun of(now: ChatItem.Steps): ChatItem.Steps {
        val prev = last
        if (prev != null && onlyThoughtGrew(prev, now)) return prev
        last = now
        return now
    }

    companion object {
        /** [b] 和 [a] 比，只有没做完的思考的字变了（有没有字没变）。 */
        fun onlyThoughtGrew(a: ChatItem.Steps, b: ChatItem.Steps): Boolean {
            if (a === b) return true
            if (a.key != b.key || a.live != b.live || a.turnRunning != b.turnRunning || a.steps.size != b.steps.size) return false
            for (k in a.steps.indices) {
                val x = a.steps[k]
                val y = b.steps[k]
                if (x === y) continue
                if (x.kind == StepKind.THOUGHT && y.kind == StepKind.THOUGHT && y.endedAt == null && x.text != y.text) {
                    if (x.text.isBlank() != y.text.isBlank()) return false
                    if (x.copy(text = y.text) != y) return false
                } else if (x != y) {
                    return false
                }
            }
            return true
        }

        /** 正在想的那一步（没做完的思考里最后一个）和它的字；没有的交回 null。 */
        fun growing(s: ChatItem.Steps): GrowingThought? =
            s.steps.lastOrNull { it.kind == StepKind.THOUGHT && it.endedAt == null }?.let { GrowingThought(it.id, it.text) }
    }
}
