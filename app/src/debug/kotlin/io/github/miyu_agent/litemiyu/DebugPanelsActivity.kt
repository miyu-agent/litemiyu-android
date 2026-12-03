package io.github.miyu_agent.litemiyu

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.unit.dp
import io.github.miyu_agent.litemiyu.engine.Pending
import io.github.miyu_agent.litemiyu.engine.noteFreeze
import io.github.miyu_agent.litemiyu.platform.Vendor
import io.github.miyu_agent.litemiyu.ui.sheets.PermissionPanel
import io.github.miyu_agent.litemiyu.ui.sheets.QuestionPanel
import io.github.miyu_agent.litemiyu.ui.theme.LiteMiyuTheme
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm

/**
 * 只在 debug 包里的入口：照核心真实会发的形状摆一个确认面板（`--es panel permission`）或者提问面板（`question`），
 * 点了的结果写在下面。核心只在对方 agent 要确认时才发 session/request_permission，假模型触发不了，所以界面在这里看。
 * `usage`、`usage_sheet`：照约定「用量明细」的例子摆一轮下面那一行、输入框下面那一行的几种样子和「这个会话」面板
 * （现在装着的核心还不带这个扩展，见 [DebugUsage]）。
 * `vendor`（`--es vendor VIVO|HONOR|HUAWEI|XIAOMI|OPPO|OTHER|real`）：把这台手机临时当成某个品牌，截帮助页「保持后台运行」的各家样子。
 * `freeze`（`--el ms <毫秒>`）：当前会话记一次「在后台被系统暂停过」（模拟器不会冻结应用），看对话页上的提示。
 * 这两个做完就关掉自己，回到原来的页面。
 */
class DebugPanelsActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val panel = intent.getStringExtra("panel") ?: "permission"
        val app = application as LiteMiyuApp
        when (panel) {
            "vendor" -> {
                val name = intent.getStringExtra("vendor")
                app.platform.hints.debugVendor(Vendor.entries.firstOrNull { it.name == name })
                finish()
                return
            }
            "freeze" -> {
                app.engine.noteFreeze(intent.getLongExtra("ms", 7 * 60_000L))
                finish()
                return
            }
        }
        enableEdgeToEdge()
        setContent {
            LiteMiyuTheme {
                var answer by remember { mutableStateOf<String?>(null) }
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.background)
                        .semantics { testTagsAsResourceId = true },
                ) {
                    Text("answer: ${answer ?: "—"}", color = LocalLm.current.dim, modifier = Modifier.padding(32.dp))
                    if (panel.startsWith("usage")) {
                        DebugUsage(sheet = panel == "usage_sheet")
                    } else if (answer == null) {
                        when (panel) {
                            "question" -> QuestionPanel(QUESTION) { answer = it.toString() }
                            else -> PermissionPanel(PERMISSION) { answer = it ?: "back = reject" }
                        }
                    }
                }
            }
        }
    }

    private companion object {
        val PERMISSION = Pending.Permission(
            id = 1,
            title = "强制推送",
            command = "git push --force origin main",
            hazard = "高危命令：会覆盖远端的提交",
            options = listOf(
                Pending.Choice("allow_once", "允许本次", allow = true),
                Pending.Choice("reject", "不允许", allow = false),
            ),
        )
        val QUESTION = Pending.Question(
            id = 2,
            message = "Please answer the following questions",
            questions = listOf(
                Pending.Ask("q1", "颜色", "选哪个颜色？🎨", listOf("红（推荐）", "绿", "蓝"), false, "q1_other"),
                Pending.Ask("q2", "功能", "要哪些功能？", listOf("日志", "通知", "导出"), true, "q2_other"),
                Pending.Ask("q3", "名字", "给这个项目起个名字", emptyList(), false, null),
            ),
        )
    }
}
