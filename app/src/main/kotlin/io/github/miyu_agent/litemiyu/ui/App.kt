package io.github.miyu_agent.litemiyu.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.engine.Engine
import io.github.miyu_agent.litemiyu.engine.Pending
import io.github.miyu_agent.litemiyu.ui.chat.ChatScreen
import io.github.miyu_agent.litemiyu.ui.sheets.PermissionPanel
import io.github.miyu_agent.litemiyu.ui.sheets.QuestionPanel
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm
import kotlinx.coroutines.launch

/**
 * 应用的根：会话抽屉（从左边滑出，现在只有「新会话」；会话列表、设置由下一步加）、当前页、盖在上面的确认和提问面板。
 * testTagsAsResourceId：测试脚本照 uiautomator dump 里的 resource-id 找按钮，不受界面语言影响。
 */
@Composable
fun App(engine: Engine) {
    val nav = remember { Navigator() }
    val drawer = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val pending by engine.pending.collectAsState()
    val c = LocalLm.current

    Box(
        Modifier
            .fillMaxSize()
            .semantics { testTagsAsResourceId = true },
    ) {
        ModalNavigationDrawer(
            drawerState = drawer,
            gesturesEnabled = drawer.isOpen,
            drawerContent = {
                ModalDrawerSheet {
                    Text(
                        "LiteMiyu",
                        color = c.accent,
                        fontWeight = FontWeight.Bold,
                        fontSize = 20.sp,
                        modifier = Modifier.padding(start = 28.dp, top = 24.dp, bottom = 16.dp),
                    )
                    NavigationDrawerItem(
                        label = { Text(stringResource(R.string.new_session)) },
                        icon = { Icon(LmIcons.Plus, null) },
                        selected = false,
                        onClick = {
                            engine.newSession()
                            scope.launch { drawer.close() }
                        },
                        modifier = Modifier
                            .padding(horizontal = 12.dp)
                            .testTag("new_session"),
                    )
                }
            },
        ) {
            when (nav.page) {
                Page.Chat -> ChatScreen(
                    engine,
                    onOpenDrawer = { scope.launch { drawer.open() } },
                    // 设置页是下一步做的；现在点了没有反应。
                    onOpenSettings = {},
                )
            }
        }
        when (val p = pending.firstOrNull()) {
            is Pending.Permission -> PermissionPanel(p) { engine.answerPermission(p.id, it) }
            is Pending.Question -> QuestionPanel(p) { engine.answerQuestion(p.id, it) }
            null -> Unit
        }
    }
    BackHandler(enabled = drawer.isOpen) { scope.launch { drawer.close() } }
    BackHandler(enabled = !drawer.isOpen && nav.canPop) { nav.pop() }
}
