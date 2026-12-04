package io.github.miyu_agent.litemiyu.ui.onboarding

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.linux.DistroState
import io.github.miyu_agent.litemiyu.linux.DistroStatus
import io.github.miyu_agent.litemiyu.linux.LinuxHub
import io.github.miyu_agent.litemiyu.linux.TaskPhase
import io.github.miyu_agent.litemiyu.platform.LinuxNotice
import io.github.miyu_agent.litemiyu.ui.settings.DistroPicker
import io.github.miyu_agent.litemiyu.linux.FailureKind
import io.github.miyu_agent.litemiyu.linux.TaskActions
import io.github.miyu_agent.litemiyu.linux.TaskAction
import io.github.miyu_agent.litemiyu.ui.settings.InstallCard
import io.github.miyu_agent.litemiyu.ui.settings.Working
import io.github.miyu_agent.litemiyu.ui.settings.distroTitle
import io.github.miyu_agent.litemiyu.ui.settings.rememberStalled
import io.github.miyu_agent.litemiyu.ui.settings.shortBy

/**
 * 首次引导「是否安装 Linux 环境」（docs/03、docs/02 第十九节）：发行版的清单（[DistroPicker]，默认选推荐的），「安装」「跳过」。
 * 点了安装，这一步上直接显示进度（[InstallCard]），能取消；装的时候「在后台继续」往下走完引导（装在前台服务里接着跑，通知上有进度）。
 * 卡住了（很久没有新的字节、新的输出）、没成的：卡片上并排写「跳过」「重试」（项目主人：下载失败要给重试和跳过），页底那排不再
 * 另画一个「跳过」；没成的还能「换一个发行版」回到清单。这一步任何时候都能往下走，不会把人卡住。
 */
@Composable
fun ColumnScope.LinuxStep(hub: LinuxHub, onNext: () -> Unit) {
    val states by hub.states.collectAsState()
    val tasks by hub.jobs.tasks.collectAsState()
    val free by hub.free.collectAsState()
    LaunchedEffect(Unit) { hub.refresh() }
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    var withTools by rememberSaveable { mutableStateOf(true) }
    val task = tasks.lastOrNull()
    val stalled by rememberStalled(task)
    // 卡片自己给了「跳过」的（卡住了、没成的），页底那排不再重复
    val cardSkips = task != null && TaskAction.SKIP in TaskActions.of(task, onboarding = true, stalled = stalled)
    val list = states?.filter { it.status !is DistroStatus.Ready }.orEmpty()
    val chosen = selected ?: defaultChoice(hub, list)
    val chosenState = list.firstOrNull { it.distro.id == chosen }
    val short = chosenState?.let { shortBy(hub, it.distro, list, withTools, free) }
    val buttons = when {
        task == null -> StepButtons(
            onSkip = onNext,
            onNext = { if (chosen != null) hub.install(chosen, withTools && hub.toolsSupported(chosen)) },
            nextEnabled = chosenState != null && short == null,
            nextLabel = if (chosenState?.status is DistroStatus.Partial) R.string.linux_resume else R.string.linux_install,
        )
        cardSkips -> StepButtons(onSkip = null)
        task.active -> StepButtons(onSkip = null, onNext = onNext, nextLabel = R.string.linux_in_background)
        else -> StepButtons(onSkip = null, onNext = onNext)
    }
    StepScaffold(buttons) {
        StepTitle(stringResource(R.string.onb_linux_title), stringResource(R.string.onb_linux_sub))
        when {
            // 「换一个发行版」：卡片拿掉以后这里回到清单
            task != null -> InstallCard(hub, task, stalled, onboarding = true, onSkip = onNext)
            states == null -> Working(stringResource(R.string.loading))
            else -> DistroPicker(hub, list, chosen, { selected = it }, withTools, { withTools = it }, free)
        }
    }
}

/** 默认选中的：推荐的（这台设备有它的包时），不然第一个有包的。 */
private fun defaultChoice(hub: LinuxHub, list: List<DistroState>): String? {
    val pickable = list.filter { it.distro.abiFor(hub.linux.abis) != null }
    return (pickable.firstOrNull { it.distro.recommended } ?: pickable.firstOrNull())?.distro?.id
}

/** 完成那一步的「Linux 环境」一行：在装的写走到哪，装好的写名字，没成的写没装成；没碰过的是 null。 */
@Composable
fun linuxSummary(hub: LinuxHub): String? {
    val tasks by hub.jobs.tasks.collectAsState()
    val task = tasks.lastOrNull() ?: return null
    val d = hub.linux.table[task.id] ?: return null
    val name = distroTitle(d)
    return when {
        task.active -> {
            val percent = task.fraction?.takeIf { task.phase != TaskPhase.FINISH }?.let { " ${(it * 100).toInt()}%" }.orEmpty()
            "$name · " + stringResource(LinuxNotice.stageText(task.phase, task.tools?.stage)) + percent
        }
        task.failure?.install == FailureKind.CANCELLED -> "$name · " + stringResource(R.string.linux_stage_cancelled)
        task.phase == TaskPhase.FAILED -> "$name · " + stringResource(R.string.linux_stage_failed)
        task.failure?.tools != null -> "$name · " + stringResource(R.string.linux_tools_missing)
        else -> name
    }
}
