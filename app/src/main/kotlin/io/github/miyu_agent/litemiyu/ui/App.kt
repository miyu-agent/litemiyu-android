package io.github.miyu_agent.litemiyu.ui

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.SideEffect
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.engine.ChatItem
import io.github.miyu_agent.litemiyu.engine.Engine
import io.github.miyu_agent.litemiyu.engine.Pending
import io.github.miyu_agent.litemiyu.engine.backToChat
import io.github.miyu_agent.litemiyu.engine.deleteSession
import io.github.miyu_agent.litemiyu.engine.dismissFreeze
import io.github.miyu_agent.litemiyu.engine.newSession
import io.github.miyu_agent.litemiyu.engine.offerOnboarding
import io.github.miyu_agent.litemiyu.engine.refreshSessions
import io.github.miyu_agent.litemiyu.engine.switchTo
import io.github.miyu_agent.litemiyu.platform.NoticeRules
import io.github.miyu_agent.litemiyu.platform.Platform
import io.github.miyu_agent.litemiyu.ui.chat.FreezeBanner
import io.github.miyu_agent.litemiyu.ui.chat.NotifyBanner
import io.github.miyu_agent.litemiyu.ui.chat.ChatScreen
import io.github.miyu_agent.litemiyu.ui.drawer.SessionDrawer
import io.github.miyu_agent.litemiyu.ui.sheets.PermissionPanel
import io.github.miyu_agent.litemiyu.ui.sheets.QuestionPanel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * 应用的根：会话抽屉（从左边滑出）、当前页（对话页，或者 [OtherPage] 里的设置、关于、首次引导）、盖在上面的确认和提问面板。
 * testTagsAsResourceId：测试脚本照 uiautomator dump 里的 resource-id 找按钮，不受界面语言影响。
 *
 * 首次引导：核心说没有一家能用的供应商时（[offerOnboarding]，一个进程里只提一次）在对话页上面打开。
 * 回到对话页时调 [backToChat]：设置里写过配置、当前会话还是空的（或者开不成），就换成一个新会话，新的配置就生效了。
 * 对话页离开时它的界面状态（输入框里的字、滚到哪儿）由 [rememberSaveableStateHolder] 留着，回来还在。
 */
@Composable
fun App(engine: Engine, nav: Navigator, platform: Platform) {
    val drawer = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val pending by engine.pending.collectAsState()
    val sessions by engine.sessions.collectAsState()
    // 只取这一层要的三样：流式时会话的状态一直在变，这一层不跟着重组。
    val openFlow = remember(engine) {
        engine.open.map { AppFacts(it.sessionId, it.running, it.cwd, !it.running && it.items.lastOrNull() is ChatItem.Footer) }.distinctUntilChanged()
    }
    val open by openFlow.collectAsState(AppFacts(null, false, "", false))
    var drawerHint by remember { mutableStateOf<String?>(null) }
    val busyHint = stringResource(R.string.switch_busy)
    val settings by engine.settings.state.collectAsState()
    val filesGranted by platform.files.granted.collectAsState()
    val notify by platform.notify.state.collectAsState()
    val freeze by engine.freeze.collectAsState()
    val freezeHintOff by platform.hints.freezeHintOff.collectAsState()
    val page = nav.page
    val saved = rememberSaveableStateHolder()
    val motion = Motion.on()
    val depthBefore = remember { intArrayOf(nav.depth) }

    // 返回键：写在页面前面，页面自己的（设置页、面板）后注册、先拿到。
    BackHandler(enabled = drawer.isOpen) { scope.launch { drawer.close() } }
    BackHandler(enabled = !drawer.isOpen && nav.canPop) { nav.pop() }

    LaunchedEffect(page, settings.providers) {
        val progress = platform.onboarding
        if (page == Page.Chat && engine.offerOnboarding(settings, progress.seen, progress.finished)) nav.push(Page.Onboarding)
    }
    LaunchedEffect(page) {
        if (page == Page.Chat) engine.backToChat() else drawer.snapTo(DrawerValue.Closed)
    }

    // 打开抽屉时重取会话列表（别处删了、核心起了标题）。
    LaunchedEffect(drawer.isOpen) {
        if (drawer.isOpen) engine.refreshSessions() else drawerHint = null
    }

    Box(
        Modifier
            .fillMaxSize()
            .semantics { testTagsAsResourceId = true },
    ) {
        ModalNavigationDrawer(
            drawerState = drawer,
            // 对话页上向右滑打开（加了门槛的，[drawerSwipeGate]）；开着时照常拖回去、点外面关；别的页面上不认手势。
            gesturesEnabled = drawer.isOpen || page == Page.Chat,
            drawerContent = {
                SessionDrawer(
                    sessions = sessions,
                    current = open.sessionId,
                    hint = drawerHint,
                    onNew = {
                        if (open.running) {
                            drawerHint = busyHint
                        } else {
                            engine.newSession()
                            scope.launch { drawer.close() }
                        }
                    },
                    onOpen = { info ->
                        if (engine.switchTo(info)) scope.launch { drawer.close() } else drawerHint = busyHint
                    },
                    onDelete = { info -> engine.deleteSession(info.sessionId) },
                    onSettings = {
                        nav.push(Page.Settings)
                        scope.launch { drawer.close() }
                    },
                )
            },
        ) {
            // 页面切换：往里走的新页从右边滑进来一点、淡入；退回来的旧页往右滑出、淡出（[Motion.SHORT] 毫秒）。
            AnimatedContent(
                targetState = page,
                transitionSpec = { pageTransition(nav.depth > depthBefore[0], motion) },
                label = "page",
            ) { shown ->
                if (shown == Page.Chat) {
                    saved.SaveableStateProvider("chat") {
                        Box(Modifier.drawerSwipeGate(enabled = !drawer.isOpen)) {
                            ChatScreen(
                                engine,
                                onOpenDrawer = { scope.launch { drawer.open() } },
                                onOpenSettings = { nav.push(Page.Providers) },
                                // 没有文件权限、只能在应用私有的目录里工作：空会话上说明一句、给去授权的入口。
                                noFileAccess = !filesGranted && platform.workDirs.isPrivate(open.cwd),
                                onPickDir = { nav.push(Page.Folders) },
                                onGrantFiles = { nav.push(Page.FileAccess) },
                                onBackgroundHelp = { nav.push(Page.Background) },
                                attacher = platform.attacher,
                                sharedRoot = remember(filesGranted) { platform.files.sharedRoot()?.path },
                                banner = {
                                    // 这一轮在后台被系统暂停过：只在那个会话里、没勾「不再提示」时说。
                                    val f = freeze
                                    if (f != null && f.sessionId == open.sessionId && !freezeHintOff) {
                                        FreezeBanner(f, onHelp = { nav.push(Page.Background) }, onDismiss = engine::dismissFreeze)
                                    }
                                    if (NoticeRules.shouldAsk(Build.VERSION.SDK_INT, notify.granted, notify.asked, open.turnEnded)) {
                                        NotifyBanner(platform.notify)
                                    }
                                },
                            )
                        }
                    }
                } else {
                    OtherPage(shown, engine, nav, platform)
                }
            }
            SideEffect { depthBefore[0] = nav.depth }
        }
        // 确认、提问的面板：出现时从下面升上来、遮罩淡入，答完淡出（[Motion.SHORT] 毫秒）。
        AnimatedContent(
            targetState = pending.firstOrNull(),
            contentKey = { it?.id },
            transitionSpec = { panelTransition(motion) },
            label = "panel",
        ) { p ->
            when (p) {
                is Pending.Permission -> PermissionPanel(p) { engine.answerPermission(p.id, it) }
                is Pending.Question -> QuestionPanel(p) { engine.answerQuestion(p.id, it) }
                null -> Unit
            }
        }
    }
}

private fun pageTransition(forward: Boolean, on: Boolean): ContentTransform {
    if (!on) return EnterTransition.None togetherWith ExitTransition.None
    val ms = Motion.SHORT
    return if (forward) {
        (slideInHorizontally(tween(ms)) { it / 6 } + fadeIn(tween(ms))) togetherWith fadeOut(tween(ms / 2))
    } else {
        fadeIn(tween(ms / 2)) togetherWith (slideOutHorizontally(tween(ms)) { it / 6 } + fadeOut(tween(ms)))
    }.apply { targetContentZIndex = if (forward) 1f else 0f }
}

private fun panelTransition(on: Boolean): ContentTransform {
    if (!on) return EnterTransition.None togetherWith ExitTransition.None
    val ms = Motion.SHORT
    return (fadeIn(tween(ms)) + slideInVertically(tween(ms)) { it / 8 }) togetherWith fadeOut(tween(ms * 2 / 3))
}

/** App 这一层要的会话状态。[turnEnded]：刚做完一轮（不在跑，最后一项是一轮下面那一行）。 */
private data class AppFacts(val sessionId: String?, val running: Boolean, val cwd: String, val turnEnded: Boolean)
