package io.github.miyu_agent.litemiyu

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import io.github.miyu_agent.litemiyu.acp.AcpEvent
import io.github.miyu_agent.litemiyu.acp.CoreNotice
import io.github.miyu_agent.litemiyu.engine.coreNotice
import io.github.miyu_agent.litemiyu.engine.noteFreeze
import io.github.miyu_agent.litemiyu.platform.Vendor
import kotlinx.coroutines.launch
import io.github.miyu_agent.litemiyu.ui.theme.LiteMiyuTheme

/**
 * 只在 debug 包里的入口（`--es panel …`；原来的 `question` 摆提问的抽屉，核心 027f0ce 起不再问人，去掉了）。
 * `usage`、`usage_sheet`：照约定「用量明细」的例子摆一轮下面那一行、输入框下面那一行的几种样子和「这个会话」面板
 * （现在装着的核心还不带这个扩展，见 [DebugUsage]）。
 * `vendor`（`--es vendor VIVO|HONOR|HUAWEI|XIAOMI|OPPO|OTHER|real`）：把这台手机临时当成某个品牌，截帮助页「保持后台运行」的各家样子。
 * `freeze`（`--el ms <毫秒>`）：当前会话记一次「在后台被系统暂停过」（模拟器不会冻结应用），看对话页上的提示。
 * `notice`（`--es text …`）：正在看的会话记一条核心的提示（`_litemiyu/session/notice`），量横幅出现、点掉时正文跳不跳。
 * 这几个做完就关掉自己，回到原来的页面。
 */
class DebugPanelsActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val panel = intent.getStringExtra("panel") ?: run {
            finish()
            return
        }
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
            "notice" -> {
                // 核心的提示（`_litemiyu/session/notice`）照核心的形状记在正在看的会话上：量横幅出现时正文跳不跳（真核心只在一轮开始时发，
                // 和你说的那一句、运行状态行同时到，分不开）。`--es text …` 给字，不给照 MCP 超上限那一句
                val engine = app.engine
                val sid = intent.getStringExtra("session") ?: engine.open.value.sessionId
                val text = intent.getStringExtra("text") ?: "MCP 服务 big-tools 的工具超过上限，超出的部分没有提供给 AI（每个服务最多 1000 个工具、单个工具 64 KiB、全部 4 MiB）"
                if (sid != null) engine.scope.launch { engine.coreNotice(AcpEvent.Notice(sid, CoreNotice("core/mcp/tools-cut", text))) }
                finish()
                return
            }
        }
        enableEdgeToEdge()
        setContent {
            LiteMiyuTheme {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.background)
                        .semantics { testTagsAsResourceId = true },
                ) {
                    if (panel.startsWith("usage")) {
                        DebugUsage(sheet = panel == "usage_sheet")
                    }
                    if (panel == "icons") DebugIcons()
                }
            }
        }
    }
}
