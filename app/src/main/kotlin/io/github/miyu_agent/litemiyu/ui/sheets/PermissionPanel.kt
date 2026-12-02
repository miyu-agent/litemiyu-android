package io.github.miyu_agent.litemiyu.ui.sheets

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.miyu_agent.litemiyu.engine.Pending
import io.github.miyu_agent.litemiyu.ui.chat.SmallStyle
import io.github.miyu_agent.litemiyu.ui.markdown.MonoBox
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm

/**
 * 确认（session/request_permission）：这一步要做什么、危险在哪、完整的命令（等宽、可滚），核心给的选项各一个按钮
 * （字用核心给的）。核心的请求里没有倒计时（到点由核心替人拒、再收回请求，面板随之消失），所以不显示。返回键等于拒绝。
 */
@Composable
fun PermissionPanel(p: Pending.Permission, onAnswer: (optionId: String?) -> Unit) {
    val c = LocalLm.current
    BottomPanel(onBack = { onAnswer(null) }) {
        Text(p.title, color = c.text, fontWeight = FontWeight.Bold, fontSize = 17.sp)
        p.hazard?.let { Text(it, color = c.error, style = SmallStyle, modifier = Modifier.padding(top = 4.dp)) }
        p.command?.let {
            Column(
                Modifier
                    .padding(vertical = 12.dp)
                    .fillMaxWidth()
                    .background(c.panel, RoundedCornerShape(6.dp))
                    .padding(12.dp),
            ) {
                MonoBox("$ $it", c.text)
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 4.dp)) {
            for (o in p.options) {
                val m = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("perm_${o.id}")
                if (o.allow) {
                    Button(onClick = { onAnswer(o.id) }, modifier = m) { Text(o.name) }
                } else {
                    OutlinedButton(onClick = { onAnswer(o.id) }, modifier = m) { Text(o.name) }
                }
            }
        }
    }
}
