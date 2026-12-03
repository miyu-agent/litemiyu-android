package io.github.miyu_agent.litemiyu.ui.sheets

import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.engine.OpenSession

/**
 * 「这个会话」面板标题下面对这个会话能做的事（同抽屉里会话的菜单，[LocalSessionActions]）：导出…。点了先收起面板。
 */
@Composable
fun SessionHeadActions(s: OpenSession, onDismiss: () -> Unit) {
    val actions = LocalSessionActions.current ?: return
    val id = s.sessionId ?: return
    Row {
        TextButton(onClick = { onDismiss(); actions.export(id) }, modifier = Modifier.testTag("sheet_export")) {
            Text(stringResource(R.string.export_menu))
        }
    }
}
