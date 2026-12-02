package io.github.miyu_agent.litemiyu.ui.onboarding

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.engine.SettingsHub
import io.github.miyu_agent.litemiyu.engine.SettingsState
import io.github.miyu_agent.litemiyu.platform.Platform
import io.github.miyu_agent.litemiyu.ui.Navigator
import io.github.miyu_agent.litemiyu.ui.files.FileAccessPanel
import io.github.miyu_agent.litemiyu.ui.chat.SmallStyle
import io.github.miyu_agent.litemiyu.ui.markdown.BodyStyle
import io.github.miyu_agent.litemiyu.ui.settings.SettingsPage
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm

/** 首次引导的四步（docs/02 第三节的 5）。 */
private val steps = listOf(R.string.step_language, R.string.step_model, R.string.step_files, R.string.step_done)

/**
 * 首次引导：没有一家能用的供应商时进来（判断来自核心，[io.github.miyu_agent.litemiyu.engine.offerOnboarding]）。
 * 语言 → 接一个模型 → 文件权限（[FileAccessPanel]）→ 完成。每一步都能跳过，跳过的从设置里还能做。返回键回上一步，第一步时退出引导。
 * 走完、退出都回对话页（[Navigator.home]）：回去时 App 调 Engine.backToChat，没说过话的会话换成新的，新的配置就生效了。
 */
@Composable
fun OnboardingPage(state: SettingsState, hub: SettingsHub, nav: Navigator, platform: Platform) {
    var step by rememberSaveable { mutableIntStateOf(0) }
    val filesGranted by platform.files.granted.collectAsState()
    DisposableEffect(Unit) {
        onDispose {
            hub.cancel()
            hub.clearNote()
        }
    }
    val next: () -> Unit = {
        hub.cancel()
        hub.clearNote()
        if (step < steps.lastIndex) step++ else nav.home()
    }
    val back: () -> Unit = {
        hub.cancel()
        hub.clearNote()
        if (step > 0) step-- else nav.home()
    }
    SettingsPage(stringResource(R.string.onboarding_title), onBack = back, scroll = step != 1) {
        Steps(step)
        when (step) {
            0 -> LanguageStep(state, hub)
            1 -> ModelStep(state, hub, Modifier.weight(1f))
            2 -> FileAccessPanel(platform)
            else -> DoneStep(state)
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            // 文件权限这一步：没给的时候只有「以后再说」，给了是「下一步」。
            if (step < 2) {
                TextButton(onClick = next, modifier = Modifier.testTag("skip")) { Text(stringResource(R.string.skip)) }
            }
            if (step == 2 && !filesGranted) {
                // 文件权限还没给：主要的按钮是上面的「允许访问所有文件」，这里只是不太显眼的「以后再说」。
                TextButton(onClick = next, modifier = Modifier.testTag("next")) { Text(stringResource(R.string.later)) }
            } else {
                Button(onClick = next, enabled = step != 1 || state.hasUsableModel, modifier = Modifier.testTag("next")) {
                    Text(stringResource(if (step == steps.lastIndex) R.string.start_using else R.string.next))
                }
            }
        }
    }
}

/** 上面一行：照终端「开头」的写法，做过的 ●、这一步 ◉、没到的 ○，中间用「—」连起来。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Steps(step: Int) {
    val c = LocalLm.current
    FlowRow(
        verticalArrangement = Arrangement.Center,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).testTag("steps"),
    ) {
        steps.forEachIndexed { k, name ->
            val mark = when {
                k < step -> "●"
                k == step -> "◉"
                else -> "○"
            }
            Text(
                "$mark ${stringResource(name)}" + if (k < steps.lastIndex) "  —  " else "",
                color = if (k == step) c.accent else c.dim,
                fontWeight = if (k == step) FontWeight.Bold else null,
                style = SmallStyle,
            )
        }
    }
}

/** 一步的标题和说明（照终端「开头」：粗体一行、下面一行说明）。 */
@Composable
fun StepTitle(title: String, sub: String) {
    val c = LocalLm.current
    Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
        Text(title, color = c.text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        Text(sub, color = c.dim, style = BodyStyle, modifier = Modifier.padding(top = 4.dp))
    }
}

/** 第四步：完成。接上了模型的写出默认对话模型；没接的说明可以在设置里接。 */
@Composable
private fun DoneStep(state: SettingsState) {
    val chat = state.providers?.chat
    StepTitle(
        stringResource(R.string.done_title),
        if (state.hasUsableModel && chat != null) stringResource(R.string.done_sub_model, chat) else stringResource(R.string.done_sub_no_model),
    )
}
