package io.github.miyu_agent.litemiyu.ui.onboarding

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import io.github.miyu_agent.litemiyu.engine.OnbStep
import io.github.miyu_agent.litemiyu.engine.OnboardingPlan
import io.github.miyu_agent.litemiyu.engine.SettingsHub
import io.github.miyu_agent.litemiyu.engine.SettingsState
import io.github.miyu_agent.litemiyu.linux.LinuxHub
import io.github.miyu_agent.litemiyu.platform.Platform
import io.github.miyu_agent.litemiyu.ui.WindowFit
import io.github.miyu_agent.litemiyu.ui.Navigator
import io.github.miyu_agent.litemiyu.ui.chat.SmallStyle
import io.github.miyu_agent.litemiyu.ui.files.FileAccessPanel
import io.github.miyu_agent.litemiyu.ui.files.rememberFileRequest
import io.github.miyu_agent.litemiyu.ui.markdown.BodyStyle
import io.github.miyu_agent.litemiyu.ui.settings.SettingsPage
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm

/**
 * 首次引导（docs/02 第七节第 5 条、第十五节）：模型（接一家、选默认模型）→ AI 提示词 → 用户身份 → 选择预设 → 文件 → 完成。
 * 每一步都能跳过，跳过的以后在设置里能改。返回键回上一步，第一步时退出引导。没有配色一步（项目主人 2026-12-04 定）：
 * 默认用壁纸的颜色，给不出时用「简洁」，要改在「设置 › 外观」。
 *
 * 走过的步骤记在应用自己的记录里（[io.github.miyu_agent.litemiyu.platform.OnboardingProgress]）：中途退出再进来，从第一个没做过的
 * 开始；开始以后已经做过的这一趟不显示、不算进步数（[OnboardingPlan.plan]）。走完、退出都回对话页（[Navigator.home]）：回去时 App 调 Engine.backToChat，
 * 没说过话的会话换成新的，新的配置就生效了。
 */
@Composable
fun OnboardingPage(state: SettingsState, hub: SettingsHub, nav: Navigator, platform: Platform) {
    val progress = platform.onboarding
    val filesGranted by platform.files.granted.collectAsState()
    val modelReady = state.hasUsableModel && state.providers?.chat != null
    val linux = platform.linux
    // 这一趟走哪几步：进来的那一刻定下（[OnboardingPlan.plan]，跳过的不算进总数、编号连续），存成名字，重建界面以后照旧
    val planned = rememberSaveable {
        // Linux 环境装没装：进来的那一刻同步看一眼目录（几个小文件），不等后台量完
        val linuxReady = linux.jobs.tasks.value.any { it.active } || linux.linux.table.distros.any { linux.linux.store.installed(it.id) != null }
        OnboardingPlan.plan(
            OnboardingPlan.steps(theme = false, linux = linux.available),
            OnboardingPlan.done(progress.seen, modelReady, filesGranted, linuxReady),
        ).let { p ->
            p.shown.joinToString(",") { it.name } + ";" + p.start
        }
    }
    val steps = remember(planned) { planned.substringBefore(';').split(',').map { OnbStep.valueOf(it) } }
    var at by rememberSaveable { mutableIntStateOf(planned.substringAfter(';').toInt()) }
    // 这一趟引导写过那一句提示词没有（[OnboardingPlan.STARTER_PROMPT]）：记在整个引导上，不记在那一步上，不然清空以后
    // 下一步、再返回，那一步重新出现时又会写回去
    var promptSeeded by rememberSaveable { mutableStateOf(false) }
    DisposableEffect(Unit) {
        onDispose {
            hub.cancel()
            hub.clearNote()
        }
    }
    val next: () -> Unit = {
        hub.cancel()
        hub.clearNote()
        val step = steps[at]
        if (step == OnbStep.DONE) {
            progress.markFinished()
            nav.home()
        } else {
            progress.markSeen(step)
            at = (at + 1).coerceAtMost(steps.lastIndex)
        }
    }
    // 最前面一页「开始引导」（docs/02 第八节第 3 条）：一句说明、一个「开始」，不算在步数里；第一步按返回回到这一页
    var intro by rememberSaveable { mutableStateOf(true) }
    val back: () -> Unit = {
        hub.cancel()
        hub.clearNote()
        if (intro) nav.home() else if (at > 0) at-- else intro = true
    }
    val names = steps.map { stepName(it) }
    // 矮窗口（docs/02 第二十八节第 11 条）：步骤条、标题、说明、第一个要点的东西摞起来放不进两百来 dp，步骤条不再占一块地方，
    // 「第几步，共几步 · 这一步的名字」改写在顶栏的标题位置（顶栏本来写的是不变的「欢迎使用」）；不矮时照旧
    val short = WindowFit.short()
    val topTitle = if (short && !intro) {
        val (n, of) = OnboardingPlan.label(names, at)
        stringResource(R.string.step_count, n, of) + " · " + names[at]
    } else {
        stringResource(R.string.onboarding_title)
    }
    // 「开始引导」前面没有页：左上角不画返回的箭头（系统的返回键照旧回对话页）
    SettingsPage(topTitle, onBack = back, scroll = false, backArrow = !intro) {
        if (intro) {
            StepScaffold(StepButtons(onSkip = null, onNext = { intro = false }, nextLabel = R.string.onb_begin)) {
                StepTitle(stringResource(R.string.onb_intro_title), stringResource(R.string.onb_intro_sub))
            }
            return@SettingsPage
        }
        if (!short) StepHeader(names, at)
        when (steps[at]) {
            OnbStep.MODEL -> ModelStep(state, hub, modelReady, onNext = next)
            // 配色一步不显示了（steps(theme = false)）；万一走到也直接往下。
            OnbStep.THEME -> LaunchedEffect(Unit) { next() }
            OnbStep.PROMPT -> PromptStep(state, hub, seeded = promptSeeded, onSeeded = { promptSeeded = true }, onNext = next)
            OnbStep.PROFILE -> ProfileStep(state, hub, onNext = next)
            OnbStep.PRESET -> PresetStep(state, hub, onNext = next)
            OnbStep.FILES -> {
                // 文件权限还没给：这一页主要的事是「允许访问」，在页底右端（docs/02 第四节「按钮的位置」）；「以后再说」紧挨在它左边。
                val request = rememberFileRequest(platform.files)
                StepScaffold(
                    if (filesGranted) {
                        StepButtons(onSkip = null, onNext = next)
                    } else {
                        StepButtons(onSkip = next, skipLabel = R.string.later, onNext = request.launch, nextLabel = R.string.files_grant_short)
                    },
                ) { FileAccessPanel(platform, request = request, grantInContent = false) }
            }
            OnbStep.LINUX -> LinuxStep(linux, onNext = next)
            OnbStep.DONE -> StepScaffold(StepButtons(onSkip = null, onNext = next, nextLabel = R.string.start_using)) {
                DoneStep(state, hub, linux)
            }
        }
    }
}

/** 比这个矮（dp）的窗口算「矮」：手机横屏是 360 上下，竖屏、平板都比它高得多。 */

@Composable
private fun stepName(step: OnbStep): String = stringResource(
    when (step) {
        OnbStep.MODEL -> R.string.step_model
        OnbStep.THEME -> R.string.look_title
        OnbStep.PROMPT -> R.string.step_prompt
        OnbStep.PROFILE -> R.string.step_profile
        OnbStep.PRESET -> R.string.step_preset
        OnbStep.FILES -> R.string.step_files
        OnbStep.LINUX -> R.string.linux_title
        OnbStep.DONE -> R.string.step_done
    },
)

/**
 * 下面一排按钮（docs/02 第四节「按钮的位置」）：主要的「下一步」（或这一页主要要做的事，[nextLabel]）在最右（[onNext] 是 null 时
 * 没有；[busy] 时原地转圈、变灰，不换字、不挪位置），次要的「跳过」「以后再说」紧挨在它的左边、轻一档（[onSkip] 是 null 时没有）。
 * 两个一起靠右，左边空着；只有「跳过」的页它也在右边，占原来主要按钮的位置。项目主人 2026-12-09：「oobe时的跳过应该在下一步的
 * 左侧而不是左下角」（原来照 Android 设置向导的页脚：次要的贴最左、主要的贴最右）。
 */
data class StepButtons(
    val onSkip: (() -> Unit)?,
    val onNext: (() -> Unit)? = null,
    val nextEnabled: Boolean = true,
    val busy: Boolean = false,
    val nextLabel: Int = R.string.next,
    val skipLabel: Int = R.string.skip,
)

/** 一步的骨架：上面是内容（[scroll] 为真时自己滚动），下面固定一排按钮（[StepButtons]）。 */
@Composable
fun ColumnScope.StepScaffold(buttons: StepButtons, scroll: Boolean = true, content: @Composable ColumnScope.() -> Unit) {
    val body = Modifier.weight(1f).fillMaxWidth()
    Column(if (scroll) body.verticalScroll(rememberScrollState()) else body) {
        content()
    }
    // 两个按钮都没有的（这一步的按钮在内容里，例如 Linux 环境没装成的卡片上的「跳过」「重试」）：不画空着的一排
    if (buttons.onSkip == null && buttons.onNext == null) return
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        // 矮窗口里按钮上下的空收一收：这一排钉在页底，窗口只有两百来 dp 时留给这一步内容的高不够
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = if (WindowFit.short()) 0.dp else 12.dp),
    ) {
        // 两个按钮一起靠右：空的在最左，次要的紧挨在主要的左边（只有次要的那一页它就在右下角）
        Spacer(Modifier.weight(1f))
        buttons.onSkip?.let { skip ->
            TextButton(onClick = skip, modifier = Modifier.heightIn(min = 48.dp).testTag("skip")) { Text(stringResource(buttons.skipLabel)) }
        }
        buttons.onNext?.let { go ->
            Button(
                onClick = go,
                enabled = buttons.nextEnabled && !buttons.busy,
                modifier = Modifier.heightIn(min = 48.dp).testTag("next"),
            ) {
                if (buttons.busy) {
                    CircularProgressIndicator(
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.padding(end = 8.dp).size(16.dp),
                    )
                }
                Text(stringResource(buttons.nextLabel))
            }
        }
    }
}

/** 一步的标题和说明（照终端「开头」：粗体一行、下面一行说明）。 */
@Composable
fun StepTitle(title: String, sub: String) {
    val c = LocalLm.current
    val short = WindowFit.short()
    Column(Modifier.padding(horizontal = 16.dp, vertical = if (short) 2.dp else 12.dp)) {
        Text(title, color = c.text, fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold)
        Text(sub, color = c.dim, style = BodyStyle, modifier = Modifier.padding(top = if (short) 2.dp else 6.dp))
    }
}

/** 最后一步：完成。写出默认对话模型和预设（照终端「模型 … · 预设 …」，这里是两行的小卡片）；没接模型的说明可以在设置里接。 */
@Composable
private fun DoneStep(state: SettingsState, hub: SettingsHub, linux: LinuxHub) {
    LaunchedEffect(state.supported) { if (state.supported == true && state.items == null) hub.loadItems() }
    val chat = state.providers?.chat
    val ready = state.hasUsableModel && chat != null
    StepTitle(stringResource(R.string.done_title), stringResource(if (ready) R.string.done_sub_ready else R.string.done_sub_no_model))
    val linuxLine = linuxSummary(linux)
    if (!ready && linuxLine == null) return
    val preset = state.items?.firstOrNull { it.key == OnboardingPlan.PRESET_KEY }
    val presetName = preset?.choices?.firstOrNull { it.value == preset.value }?.label
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .background(MaterialTheme.colorScheme.surfaceContainer, RoundedCornerShape(16.dp))
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .testTag("done_summary"),
    ) {
        if (ready) SummaryRow(stringResource(R.string.done_model), chat)
        if (ready && presetName != null) SummaryRow(stringResource(R.string.done_preset), presetName)
        // 装了、在装、没装成的 Linux 环境（没碰过这一步的不写）
        if (linuxLine != null) SummaryRow(stringResource(R.string.done_linux), linuxLine)
    }
}

@Composable
private fun SummaryRow(label: String, value: String) {
    val c = LocalLm.current
    // 名字在上、值在下（值是「供应商/模型」，可以很长）：一行并排时，值一长要么把名字挤成一列一个字，要么把最后的模型名省掉。
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        Text(label, color = c.dim, style = SmallStyle)
        Text(value, color = c.text, style = BodyStyle, fontWeight = FontWeight.Medium)
    }
}
