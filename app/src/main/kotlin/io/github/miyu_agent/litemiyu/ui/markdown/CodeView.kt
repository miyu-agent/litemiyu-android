package io.github.miyu_agent.litemiyu.ui.markdown

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.markdown.MdBlock
import io.github.miyu_agent.litemiyu.ui.LmIcons
import io.github.miyu_agent.litemiyu.ui.rememberCopier
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm

/** 代码块：上面一行语言名和复制键，下面等宽、横向可滚、长的限高；不做语法高亮。 */
@Composable
fun CodeView(code: MdBlock.Code, modifier: Modifier = Modifier) {
    val c = LocalLm.current
    val copy = rememberCopier()
    Column(
        modifier
            .fillMaxWidth()
            .background(c.panel, RoundedCornerShape(6.dp)),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 12.dp)) {
            // 只写语言名；没写语言的不写标签，只留复制键。
            code.language?.let { Text(it, color = c.dim, fontSize = 12.sp) }
            Spacer(Modifier.weight(1f))
            IconButton(onClick = { copy(code.text) }) {
                Icon(LmIcons.Copy, stringResource(R.string.copy), tint = c.dim, modifier = Modifier.size(18.dp))
            }
        }
        MonoBox(code.text, c.text, Modifier.padding(start = 12.dp, end = 12.dp, bottom = 10.dp))
    }
}
