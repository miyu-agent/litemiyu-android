package io.github.miyu_agent.litemiyu.ui.markdown

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.markdown.MdBlock
import io.github.miyu_agent.litemiyu.markdown.code.CodeColorings
import io.github.miyu_agent.litemiyu.markdown.code.CodeLanguages
import io.github.miyu_agent.litemiyu.ui.LmIcons
import io.github.miyu_agent.litemiyu.ui.rememberCopier
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm

/**
 * 代码块：写了语言的，上面一行语言名和复制键，下面等宽、横向可滚、长的限高；没写语言的不要那一行，复制键浮在右上角（垫着代码块的底色，
 * 第一行很长时盖住那一截字，不和字叠在一起）。横着滚的字末尾多留复制键那么宽的空（[COPY_BOX] 减去右边的留白，[MonoBox] 的 endGap）：
 * 滚到头时最后一个字完整地露在复制键左边（帮手一百三十四；原来 `1,2,…,120` 滚到头「120」压在复制键底下）。miyu-web 的复制键在代码上面
 * 单独的一栏，从来不盖字；这里没写语言的不要那一栏（docs/02 第八类「代码块上空的一栏」），所以让出末尾。
 *
 * 写了终端认得的语言的上色（docs/02 第七节第 2 条，[io.github.miyu_agent.litemiyu.markdown.code]）：流式时这一块一直在长，
 * [CodeColorings] 找到它上一次的那一份、只分新来的行；没写语言、不认得的照原样单色。
 *
 * 横着拖：整块（带底色的这一块，连留白、语言那一行）都能横着拖代码（panelScroll，和里面字那一层共用一个滚动的状态），不只是字那一层；
 * 不然手指落在留白、语言那一行上往左拖，拖的是右侧边栏（帮手一百三十一：在出的时候正文一直往上走，手指常落在这些地方）。
 */
@Composable
fun CodeView(code: MdBlock.Code, modifier: Modifier = Modifier) {
    val c = LocalLm.current
    val copy = rememberCopier()
    val shape = RoundedCornerShape(6.dp)
    val language = code.language
    val dir = LocalLayoutDirection.current
    if (language == null) {
        val across = rememberKeptScroll(keepKey(MONO_KEY, code.text))
        Box(modifier.fillMaxWidth().background(c.panel, shape).panelScroll(across, dir)) {
            val t = MdType.current
            val gap = (COPY_BOX - t.codePadH).coerceAtLeast(0f).dp
            MonoBox(code.text, c.text, Modifier.padding(horizontal = t.codePadH.dp, vertical = t.codePadV.dp), style = CodeStyle, shared = across, endGap = gap)
            // 垫底色的那一块就是 40dp 的这一格（按钮的触摸范围照规矩不小于 48dp，往外多出来的不画）
            Box(Modifier.align(Alignment.TopEnd).size(COPY_BOX.dp).background(c.panel, shape)) {
                IconButton(onClick = { copy(code.text) }, modifier = Modifier.fillMaxSize()) {
                    Icon(LmIcons.Copy, stringResource(R.string.copy), tint = c.dim, modifier = Modifier.size(18.dp))
                }
            }
        }
        return
    }
    val lang = remember(language) { CodeLanguages.find(language) }
    // 名字同 MonoBox、CodeBox 自己取的（[keepKey]）：出完换成可以选字的那一份时照它取回
    val across = rememberKeptScroll(keepKey(if (lang == null) MONO_KEY else CODE_KEY, code.text))
    Column(modifier.fillMaxWidth().background(c.panel, shape).panelScroll(across, dir)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = MdType.current.codePadH.dp)) {
            Text(language, color = c.dim, fontSize = 12.sp)
            Spacer(Modifier.weight(1f))
            IconButton(onClick = { copy(code.text) }) {
                Icon(LmIcons.Copy, stringResource(R.string.copy), tint = c.dim, modifier = Modifier.size(18.dp))
            }
        }
        val box = Modifier.padding(start = MdType.current.codePadH.dp, end = MdType.current.codePadH.dp, bottom = MdType.current.codePadV.dp)
        if (lang == null) {
            MonoBox(code.text, c.text, box, style = CodeStyle, shared = across)
        } else {
            val colored = remember(lang, code.text) { CodeColorings.of(lang, code.text.removeSuffix("\n")) }
            CodeBox(colored, c.text, box, style = CodeStyle, shared = across)
        }
    }
}

/** 没写语言的代码块右上角复制键那一格的边长（dp）。 */
private const val COPY_BOX = 40f
