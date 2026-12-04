package io.github.miyu_agent.litemiyu.ui.chat

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout

/**
 * 对话页最底下一块：[content]（输入框下面那一行用量）贴着输入区的下沿，再往下是系统的导航条。键盘弹出时这一行被键盘盖住
 * （docs/02 第二十节：「键盘弹出时下面那一行藏起来，只留输入框的两行」），输入区贴着键盘的上沿：
 * 这一块的高 = max(这一行 + 导航条, 键盘)。
 *
 * 这样藏不另外多出一段高度变化：键盘从下往上先盖住这一行（输入区和正文这时不动），盖满以后输入区跟着键盘往上走，整段是键盘自己的
 * 那一条曲线，正文的视口照旧只跟着键盘变（跟随器把它当成键盘的那一份，docs/02 第十一节第 5、18 条）。要是键盘一动就把这一行收掉，
 * 视口会先变高一截、再跟着键盘变矮，同一刻两件事反着走。键盘的高度只在排版这一步读，键盘在动时不重组。
 * 平板上浮着的键盘不报高度（是 0），这一行照旧露着。
 */
@Composable
fun UnderKeyboard(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val bars = WindowInsets.systemBars.union(WindowInsets.displayCutout)
    val ime = WindowInsets.ime
    Layout(content, modifier) { measurables, constraints ->
        val placeables = measurables.map { it.measure(constraints.copy(minHeight = 0)) }
        val line = placeables.maxOfOrNull { it.height } ?: 0
        val h = maxOf(line + bars.getBottom(this), ime.getBottom(this))
        layout(constraints.maxWidth, h) { placeables.forEach { it.place(0, 0) } }
    }
}
