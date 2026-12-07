package io.github.miyu_agent.litemiyu.ui.drawer

import android.content.Context
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import io.github.miyu_agent.litemiyu.ui.flash.Flash
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.engine.Engine
import io.github.miyu_agent.litemiyu.engine.Removal
import io.github.miyu_agent.litemiyu.engine.removed
import io.github.miyu_agent.litemiyu.ui.settings.DialogTags
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm

/**
 * 多选里点了删除：先问一句「删除选中的 N 个会话？」，里面有在跑的（一轮在跑、后台任务在跑，[busy] 个）写明会被停下（派工单要求；
 * miyu-web 一点就删、不问，终端要再按一次 Ctrl+D）。「删除」是红的。打 `/delete` 删正在看的这一个也用它，[title] 换成问那一个的话
 * （ChatCommands.kt）。
 */
@Composable
internal fun RemoveSessionsDialog(count: Int, busy: Int, onConfirm: () -> Unit, onDismiss: () -> Unit, title: String? = null) {
    val c = LocalLm.current
    val note = when {
        busy == 0 -> null
        count == 1 -> stringResource(R.string.drawer_delete_busy_one)
        else -> pluralStringResource(R.plurals.drawer_delete_busy, busy, busy)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = DialogTags,
        title = { Text(title ?: pluralStringResource(R.plurals.drawer_delete_ask, count, count)) },
        text = note?.let { { Text(it) } },
        confirmButton = {
            TextButton(onClick = onConfirm, modifier = Modifier.testTag("confirm")) {
                Text(stringResource(R.string.session_delete), color = c.error)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.testTag("dismiss")) { Text(stringResource(R.string.cancel)) }
        },
    )
}

/**
 * 一批删完（[Engine.removed]）：有没删成的弹一句（照 miyu-web `ui/app.js` 的 removeMany：只删一个的写原因，几个的写「N 个删除失败：
 * 第一个的原因」）；核心不在了的原因写「核心退出了」。全删成了不说话（删成的那几行已经从列表上走了）。
 */
@Composable
fun RemovalFlashes(engine: Engine) {
    val context = LocalContext.current
    LaunchedEffect(engine) {
        engine.removed.collect { r -> failedText(context, r)?.let { Flash.show(context, it, long = true) } }
    }
}

private fun failedText(context: Context, r: Removal): String? {
    val first = r.failed.entries.firstOrNull() ?: return null
    val reason = first.value ?: context.getString(R.string.core_exited)
    return if (r.ids.size == 1) reason else context.getString(R.string.drawer_delete_failed, r.failed.size, reason)
}
