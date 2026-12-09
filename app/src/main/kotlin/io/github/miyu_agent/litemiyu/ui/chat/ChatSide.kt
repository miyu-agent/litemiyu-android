package io.github.miyu_agent.litemiyu.ui.chat

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import io.github.miyu_agent.litemiyu.acp.LoopState
import io.github.miyu_agent.litemiyu.engine.Engine
import io.github.miyu_agent.litemiyu.engine.OpenSession
import io.github.miyu_agent.litemiyu.engine.loopStopsNow
import io.github.miyu_agent.litemiyu.engine.stopLoop
import io.github.miyu_agent.litemiyu.ui.Haptics
import io.github.miyu_agent.litemiyu.ui.side.JobOutputPage
import io.github.miyu_agent.litemiyu.ui.side.JumpSheet
import io.github.miyu_agent.litemiyu.ui.side.SidePanel
import io.github.miyu_agent.litemiyu.ui.side.SideState
import io.github.miyu_agent.litemiyu.ui.side.StatusSheet
import io.github.miyu_agent.litemiyu.acp.PresetsApi
import io.github.miyu_agent.litemiyu.ui.sheets.PresetDialogs
import io.github.miyu_agent.litemiyu.ui.sheets.PresetSheet
import kotlinx.coroutines.launch

/**
 * 侧边栏点进去的几页开着哪一页（ChatScreen 超过 400 行拆出来的）：一条后台命令的输出页（[outputJob]，属于会话 [outputSession]），
 * 循环的详情（[loop]：从侧边栏开的那一刻主会话的循环）。页面被系统重建以后输出页还开着（docs/02 第二十七节）。
 */
@Stable
internal class SidePages(session: String? = null, job: String? = null) {
    var outputSession by mutableStateOf(session)
        private set
    var outputJob by mutableStateOf(job)
        private set
    var loop by mutableStateOf<LoopState?>(null)

    fun output(sessionId: String, job: String) {
        outputSession = sessionId
        outputJob = job
    }

    fun closeOutput() {
        outputSession = null
        outputJob = null
    }

    companion object {
        val saver = Saver<SidePages, List<String?>>(save = { listOf(it.outputSession, it.outputJob) }, restore = { SidePages(it[0], it[1]) })
    }
}

@Composable
internal fun rememberSidePages(): SidePages = rememberSaveable(saver = SidePages.saver) { SidePages() }

/**
 * 对话页上盖着的那几样（docs/02 第十八、二十节）：这个会话的状态面板（点用量那一行开，[SHEET_STATUS]；看着子代理时不开）、跳转消息（[SHEET_JUMPS]，同样），右侧边栏，
 * 侧边栏点进去的后台命令输出页（盖在侧边栏上面，返回回到侧边栏；只画主会话的，换了会话收起）、循环的详情（同输入框上面那一格开的那一份）。
 */
@Composable
internal fun ChatSide(
    engine: Engine,
    s: OpenSession,
    side: SideState?,
    pages: SidePages,
    follower: Follower,
    sheet: Int,
    setSheet: (Int) -> Unit,
    canChangeDir: Boolean,
    noFileAccess: Boolean,
    onPickDir: () -> Unit,
    onGrantFiles: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val haptics = Haptics.current()
    val main = s.agent?.parent ?: s.sessionId
    if (sheet == SHEET_STATUS && s.agent == null) {
        StatusSheet(
            engine, canChangeDir, noFileAccess,
            onPickDir = onPickDir,
            onGrantFiles = onGrantFiles,
            onDismiss = { setSheet(SHEET_NONE) },
            onPresets = { setSheet(SHEET_PRESET) }.takeIf { engine.presets.version >= PresetsApi.SWITCH_VERSION },
        )
    }
    // 跳转消息（加号菜单、`/jump`）：自己的面板，点一句收面板、跳过去
    if (sheet == SHEET_JUMPS && s.agent == null) {
        JumpSheet(
            engine, follower,
            onJump = { key -> scope.launch { follower.jumpTo(engine.open.value.items, key) } },
            onDismiss = { setSheet(SHEET_NONE) },
        )
    }
    // 换预设（`/preset`、「这个会话」里的「切换预设」，docs/02 第三十节）：看着子代理时不开；要问的那一句、弹的话不论面板开没开都在
    if (sheet == SHEET_PRESET && s.agent == null) PresetSheet(engine, s.preset?.id, s.sessionId, onDismiss = { setSheet(SHEET_NONE) }, currentState = s.preset?.state)
    PresetDialogs(engine)
    // 从侧边栏点子代理切进去看、再回到这个主会话：侧边栏开回来（miyu-web 进子代理时这一栏一直留着，回来还是开着的）；切到别的会话就不开了
    if (side != null) {
        LaunchedEffect(s.agent == null, s.sessionId) {
            val want = side.reopenFor ?: return@LaunchedEffect
            if (s.agent != null) return@LaunchedEffect
            side.reopenFor = null
            if (want == s.sessionId) side.open()
        }
        SidePanel(side, engine, onOutput = pages::output, onLoop = { pages.loop = it })
    }
    val outSid = pages.outputSession
    val outJob = pages.outputJob
    if (outSid != null && outJob != null) {
        if (outSid == main) JobOutputPage(engine, outSid, outJob, onDismiss = pages::closeOutput)
        else LaunchedEffect(outSid, main) { pages.closeOutput() }
    }
    // 循环的详情：主会话开着看的是现在的（时刻、次数跟着变）；看着子代理时是侧边栏点开那一刻主会话的那一份
    val opened = pages.loop
    if (opened != null) {
        val loop = if (s.agent == null) s.loop else opened
        if (loop == null) {
            LaunchedEffect(Unit) { pages.loop = null }
        } else {
            LoopSheet(
                loop,
                // 「这一轮结束以后停止」：只有旧的核心（停循环要等这一轮结束）才写
                s.agent == null && s.running && !engine.loopStopsNow,
                onStop = { haptics.press(); pages.loop = null; main?.let { engine.stopLoop(it) } },
                onDismiss = { pages.loop = null },
            )
        }
    }
}
