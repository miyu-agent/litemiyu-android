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
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.SideEffect
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.miyu_agent.litemiyu.ui.flash.Flash
import io.github.miyu_agent.litemiyu.ui.sheets.ExportSheet
import io.github.miyu_agent.litemiyu.ui.sheets.LocalSessionActions
import io.github.miyu_agent.litemiyu.ui.sheets.SessionActions
import androidx.compose.ui.platform.LocalContext
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.engine.CoreStatus
import io.github.miyu_agent.litemiyu.engine.rename
import io.github.miyu_agent.litemiyu.engine.dismissNotice
import io.github.miyu_agent.litemiyu.ui.drawer.RenameFlashes
import io.github.miyu_agent.litemiyu.ui.drawer.RemovalFlashes
import io.github.miyu_agent.litemiyu.ui.theme.LocalDark
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import io.github.miyu_agent.litemiyu.engine.ChatItem
import io.github.miyu_agent.litemiyu.engine.Listed
import io.github.miyu_agent.litemiyu.engine.Engine
import io.github.miyu_agent.litemiyu.engine.backToChat
import io.github.miyu_agent.litemiyu.engine.deleteSessions
import io.github.miyu_agent.litemiyu.engine.removal
import io.github.miyu_agent.litemiyu.engine.dismissFreeze
import io.github.miyu_agent.litemiyu.engine.newSession
import io.github.miyu_agent.litemiyu.engine.offerOnboarding
import io.github.miyu_agent.litemiyu.engine.refreshSessions
import io.github.miyu_agent.litemiyu.engine.switchTo
import io.github.miyu_agent.litemiyu.platform.NoticeRules
import io.github.miyu_agent.litemiyu.platform.Platform
import io.github.miyu_agent.litemiyu.platform.UpdateRules
import io.github.miyu_agent.litemiyu.ui.chat.DockBanners
import io.github.miyu_agent.litemiyu.ui.chat.ChatScreen
import io.github.miyu_agent.litemiyu.ui.chat.SessionViews
import io.github.miyu_agent.litemiyu.ui.drawer.SessionDrawer
import io.github.miyu_agent.litemiyu.ui.chat.LocalAnimClock
import io.github.miyu_agent.litemiyu.ui.chat.rememberAnimClock
import io.github.miyu_agent.litemiyu.engine.dismissOtherNote
import io.github.miyu_agent.litemiyu.ui.side.LocalSide
import io.github.miyu_agent.litemiyu.ui.side.rememberSideState
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * 应用的根：会话抽屉（从左边滑出）、当前页（对话页，或者 [OtherPage] 里的设置、关于、首次引导）、盖在上面的提问面板。
 * testTagsAsResourceId：测试脚本照 uiautomator dump 里的 resource-id 找按钮，不受界面语言影响。
 *
 * 首次引导：核心说没有一家能用的供应商时（[offerOnboarding]，一个进程里只提一次）在对话页上面打开。
 * 回到对话页时调 [backToChat]：设置里写过配置、当前会话还是空的（或者开不成），就换成一个新会话，新的配置就生效了。
 * 对话页离开时它的界面状态（输入框里的字、滚到哪儿）由 [rememberSaveableStateHolder] 留着，回来还在。
 */
@Composable
fun App(engine: Engine, nav: Navigator, platform: Platform, views: SessionViews) {
    val drawer = rememberDrawerState(DrawerValue.Closed)
    // 右侧边栏（docs/02 第十八节）：对话页顶栏的按钮、状态行的圆环、加号菜单打开，对话区里往左滑也能拉开（[drawerSwipeGate]）
    val side = rememberSideState()
    val scope = rememberCoroutineScope()
    // 代码块、表格滚到头了接着拖：往左的交给右侧边栏、往右的交给会话列表（[SwipeHandoff]，docs/02 第十八节「横着拖归谁」）
    val handoff = remember(side) { SwipeHandoff(side) { scope.launch { drawer.open() } } }
    val sessions by engine.sessions.collectAsState()
    // 只取这一层要的三样：流式时会话的状态一直在变，这一层不跟着重组。
    val openFlow = remember(engine) {
        // 在看子代理的对话时（docs/02 第二十一节）这一层照派它的那个会话：抽屉上标着它，横幅、小点照它算
        engine.open.map { AppFacts(it.agent?.parent ?: it.sessionId, it.running && it.agent == null, it.cwd, it.agent == null && !it.running && it.items.lastOrNull() is ChatItem.Footer, it.spoke, it.notices) }.distinctUntilChanged()
    }
    val open by openFlow.collectAsState(AppFacts(null, false, "", false, false, emptyList()))
    // 会话列表上的标记（在跑、在等你、做完了没看）；不在看的会话有事时的横幅
    val activity by engine.activity.collectAsState()
    val otherNote by engine.otherNote.collectAsState()
    // 正在删的一批（抽屉先不画、写进度）
    val removal by engine.removal.collectAsState()
    val dark = LocalDark.current
    // 抽屉和对话页共用一块表：同一屏上转圈、流光不管几处在动，每秒只多那几拍
    val animClock = rememberAnimClock()
    val settings by engine.settings.state.collectAsState()
    val filesGranted by platform.files.granted.collectAsState()
    val notify by platform.notify.state.collectAsState()
    val freeze by engine.freeze.collectAsState()
    val freezeHintOff by platform.hints.freezeHintOff.collectAsState()
    val updateOffer by platform.updates.offer.collectAsState()
    val updateAuto by platform.updates.auto.collectAsState()
    val page = nav.page
    val saved = rememberSaveableStateHolder()
    val motion = Motion.on()
    val depthBefore = remember { intArrayOf(nav.depth) }

    val core by engine.core.collectAsState()
    val copier = rememberCopier()
    val context = LocalContext.current
    // Android 13 起系统复制以后自己在左下角弹一个预览，那时不另说（同 `/copy`，ChatCommands.kt；一件事说两遍）
    val copyId = remember(copier) {
        { id: String ->
            copier(id)
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) Flash.show(context, R.string.session_id_copied)
        }
    }
    RenameFlashes(engine)
    RemovalFlashes(engine)
    // 导出：抽屉里会话的菜单、「这个会话」面板点了「导出…」的那个会话（不是正在看的先切过去，面板等它载入完再写）
    var exporting by remember { mutableStateOf<String?>(null) }
    val actions = remember(engine, core, copyId) {
        SessionActions(
            rename = if ((core as? CoreStatus.Ready)?.rename == true) ({ id, how -> engine.rename(id, how) }) else null,
            // 导出别的会话不切过去（miyu-web 不切）：Engine 在后台载入它那一份
            export = { id -> exporting = id },
            copyId = copyId,
        )
    }

    // 返回键：写在页面前面，页面自己的（设置页、面板）后注册、先拿到。
    BackHandler(enabled = drawer.isOpen) { scope.launch { drawer.close() } }
    BackHandler(enabled = !drawer.isOpen && nav.canPop) { nav.pop() }

    LaunchedEffect(page, settings.providers) {
        val progress = platform.onboarding
        if (page == Page.Chat && engine.offerOnboarding(settings, progress.seen, progress.finished)) nav.push(Page.Onboarding)
    }
    LaunchedEffect(page) {
        if (page == Page.Chat) {
            engine.backToChat()
        } else {
            drawer.snapTo(DrawerValue.Closed)
            side.snapClosed()
        }
    }

    // 打开抽屉时重取会话列表（别处删了、核心起了标题）。
    LaunchedEffect(drawer.isOpen) {
        if (drawer.isOpen) engine.refreshSessions()
    }

    exporting?.let { id -> ExportSheet(engine, id, onDismiss = { exporting = null }) }
    CompositionLocalProvider(LocalAnimClock provides animClock, LocalSessionActions provides actions, LocalSide provides side) {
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
                        // 没说过话的会话不列、不算进会话数（[Listed]）
                        sessions = remember(sessions, open.sessionId, open.spoke, activity) {
                            Listed.visible(sessions, open.sessionId, open.spoke, activity.filterValues { it.busy }.keys)
                        },
                        current = open.sessionId,
                        activity = activity,
                        // 抽屉开着、或者正在拉开时转圈才走表
                        moving = drawer.isOpen || drawer.isAnimationRunning,
                        removal = removal,
                        dark = dark,
                        onNew = {
                            engine.newSession()
                            scope.launch { drawer.close() }
                        },
                        onOpen = { info ->
                            if (engine.switchTo(info)) scope.launch { drawer.close() }
                        },
                        onDelete = { ids -> engine.deleteSessions(ids) },
                        onCopyId = { info -> actions.copyId(info.sessionId) },
                        onRename = actions.rename?.let { r -> { info, how -> r(info.sessionId, how) } },
                        onExport = { info ->
                            actions.export(info.sessionId)
                            scope.launch { drawer.close() }
                        },
                        onSettings = {
                            nav.push(Page.Settings)
                            scope.launch { drawer.close() }
                        },
                        // 「设置」那一行右边换明暗：写进外观的偏好（和「设置 › 外观」的「明暗」是同一个）；切完和手机一样的回到跟随系统
                        onToggleTheme = { platform.appearance.toggleDark(dark) },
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
                            Box(Modifier.drawerSwipeGate(enabled = !drawer.isOpen && !side.target, side = side, handoff = handoff)) {
                                ChatScreen(
                                    engine,
                                    onOpenDrawer = { scope.launch { drawer.open() } },
                                    // 别的会话在等你、做完了没看：菜单按钮上一个小点（抽屉关着时也知道）
                                    menuDot = activity.any { (id, a) -> id != open.sessionId && (a.waiting || a.unseen != null) },
                                    sessionsOpen = drawer.isOpen,
                                    onOpenSettings = { nav.push(Page.Providers) },
                                    onPickDefault = { nav.push(Page.DefaultModel(vision = false)) },
                                    onAddProvider = { nav.push(Page.AddProvider) },
                                    // 没有文件权限、只能在应用私有的目录里工作：空会话上说明一句、给去授权的入口。
                                    noFileAccess = !filesGranted && platform.workDirs.isPrivate(open.cwd),
                                    onPickDir = { nav.push(Page.Folders) },
                                    onGrantFiles = { nav.push(Page.FileAccess) },
                                    onBackgroundHelp = { nav.push(Page.Background) },
                                    views = views,
                                    attacher = platform.attacher,
                                    sharedRoot = remember(filesGranted) { platform.files.sharedRoot()?.path },
                                    // 输入框上面那一叠的提示条：每一条出来、收回去都是这一叠里同一个过渡（docs/02 第十一节第 20 条，[DockBanners]）
                                    banner = {
                                        DockBanners(
                                            // 不在看的会话有事了：一条小横幅，点了切过去
                                            other = otherNote?.takeIf { it.sessionId != open.sessionId },
                                            onOpenOther = { n -> engine.switchTo(n.sessionId) },
                                            onDismissOther = engine::dismissOtherNote,
                                            // 核心给人看的提示（MCP 工具超过上限……）：一条一张，点掉了这次运行里不再出
                                            notices = open.notices,
                                            onDismissNotice = { n -> open.sessionId?.let { engine.dismissNotice(it, n.key, n.text) } },
                                            // 这一轮在后台被系统暂停过：只在那个会话里、没勾「不再提示」时说。
                                            freeze = freeze?.takeIf { it.sessionId == open.sessionId && !freezeHintOff },
                                            onFreezeHelp = { nav.push(Page.Background) },
                                            onDismissFreeze = engine::dismissFreeze,
                                            // 有新版：自动检查开着、没跳过这一版时说（docs/02 第三十六节）
                                            update = updateOffer?.takeIf { UpdateRules.showInChat(it, updateAuto) },
                                            onSkipUpdate = platform.updates::skip,
                                            onUnskipUpdate = platform.updates::unskip,
                                            onCloseUpdate = platform.updates::close,
                                            // 问通知：等一轮结束的过渡都停了再出来（docs/02 第十一节第 6 条）
                                            notify = platform.notify.takeIf { NoticeRules.shouldAsk(Build.VERSION.SDK_INT, notify.granted, notify.asked, open.turnEnded) },
                                        )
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

/** App 这一层要的会话状态。[turnEnded]：刚做完一轮（不在跑，最后一项是一轮下面那一行）。 */
private data class AppFacts(
    val sessionId: String?,
    val running: Boolean,
    val cwd: String,
    val turnEnded: Boolean,
    val spoke: Boolean,
    /** 核心给人看的提示（docs/01 第二十三节），横幅那一格画。 */
    val notices: List<io.github.miyu_agent.litemiyu.acp.CoreNotice>,
)
