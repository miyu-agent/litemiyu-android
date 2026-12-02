package io.github.miyu_agent.litemiyu.ui.sheets

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.engine.Pending
import io.github.miyu_agent.litemiyu.ui.chat.SmallStyle
import io.github.miyu_agent.litemiyu.ui.markdown.BodyStyle
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm

/**
 * 提问（表单）：每道题的题面、选项（单选、多选）、「自己写」的输入框；「提交」和「跳过」。返回键等于跳过。
 * 交给 Engine 的是表单的格子：单选是选中的字，多选是字的列表，自己写的放进 qN_other（没有选项的题放进 qN）。
 */
@Composable
fun QuestionPanel(q: Pending.Question, onAnswer: (Map<String, Any>?) -> Unit) {
    val c = LocalLm.current
    val single = remember(q.id) { mutableStateMapOf<String, String>() }
    val multi = remember(q.id) { mutableStateMapOf<String, Set<String>>() }
    val typed = remember(q.id) { mutableStateMapOf<String, String>() }
    BottomPanel(onBack = { onAnswer(null) }) {
        Text(q.message.ifBlank { stringResource(R.string.question_title) }, color = c.text, fontWeight = FontWeight.Bold, fontSize = 17.sp)
        for (ask in q.questions) {
            Text(ask.title, color = c.accent, style = SmallStyle, modifier = Modifier.padding(top = 16.dp))
            if (ask.question.isNotBlank() && ask.question != ask.title) {
                Text(ask.question, color = c.text, style = BodyStyle)
            }
            if (ask.multiple) Text(stringResource(R.string.choose_any), color = c.dim, style = SmallStyle)
            for (choice in ask.choices) {
                val picked = if (ask.multiple) multi[ask.field].orEmpty().contains(choice) else single[ask.field] == choice
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clickable {
                            if (ask.multiple) {
                                val now = multi[ask.field].orEmpty()
                                multi[ask.field] = if (choice in now) now - choice else now + choice
                            } else {
                                single[ask.field] = choice
                            }
                        }
                        .testTag("choice_${ask.field}_${ask.choices.indexOf(choice)}"),
                ) {
                    val mark = when {
                        ask.multiple && picked -> "☑"
                        ask.multiple -> "☐"
                        picked -> "◉"
                        else -> "○"
                    }
                    Text(mark, color = if (picked) c.accent else c.dim, style = BodyStyle)
                    Spacer(Modifier.width(12.dp))
                    Text(choice, color = c.text, style = BodyStyle)
                }
            }
            val typedField = ask.other ?: ask.field.takeIf { ask.choices.isEmpty() }
            if (typedField != null) {
                OutlinedTextField(
                    value = typed[typedField].orEmpty(),
                    onValueChange = { typed[typedField] = it },
                    placeholder = { Text(stringResource(R.string.own_answer)) },
                    textStyle = BodyStyle,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp)
                        .testTag("typed_$typedField"),
                )
            }
        }
        Row(
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 20.dp),
        ) {
            TextButton(onClick = { onAnswer(null) }, modifier = Modifier.heightIn(min = 48.dp).testTag("q_skip")) {
                Text(stringResource(R.string.skip))
            }
            Spacer(Modifier.width(8.dp))
            Button(
                onClick = {
                    val out = LinkedHashMap<String, Any>()
                    single.forEach { (k, v) -> out[k] = v }
                    multi.forEach { (k, v) -> if (v.isNotEmpty()) out[k] = v.toList() }
                    typed.forEach { (k, v) -> if (v.isNotBlank()) out[k] = v.trim() }
                    onAnswer(out)
                },
                modifier = Modifier.heightIn(min = 48.dp).testTag("q_submit"),
            ) {
                Text(stringResource(R.string.submit))
            }
        }
    }
}
