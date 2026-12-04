package io.github.miyu_agent.litemiyu.ui.chat

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import io.github.miyu_agent.litemiyu.ui.Haptics
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.miyu_agent.litemiyu.R
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import io.github.miyu_agent.litemiyu.engine.CommandMenu
import io.github.miyu_agent.litemiyu.engine.CoreStatus
import io.github.miyu_agent.litemiyu.engine.TipFacts
import io.github.miyu_agent.litemiyu.engine.Tips
import io.github.miyu_agent.litemiyu.engine.Engine
import io.github.miyu_agent.litemiyu.engine.AskTimer
import io.github.miyu_agent.litemiyu.engine.Pending
import io.github.miyu_agent.litemiyu.ui.asking.AskSlot
import io.github.miyu_agent.litemiyu.ui.asking.AskingDrawer
import io.github.miyu_agent.litemiyu.engine.refreshModelFacts
import io.github.miyu_agent.litemiyu.engine.SessionStatus
import io.github.miyu_agent.litemiyu.engine.retryLoad
import io.github.miyu_agent.litemiyu.engine.restore
import io.github.miyu_agent.litemiyu.engine.undoLast
import io.github.miyu_agent.litemiyu.ui.LmIcons
import io.github.miyu_agent.litemiyu.ui.drawer.KeepDraftPerSession
import io.github.miyu_agent.litemiyu.ui.drawer.MenuDot
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm
import kotlinx.coroutines.launch
import android.widget.Toast
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import io.github.miyu_agent.litemiyu.ui.sheets.JobsSheet
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.github.miyu_agent.litemiyu.ui.media.FileActions
import io.github.miyu_agent.litemiyu.ui.media.LocalFileUriHandler
import io.github.miyu_agent.litemiyu.engine.Attachment
import io.github.miyu_agent.litemiyu.engine.VisionHint
import io.github.miyu_agent.litemiyu.engine.providerOf
import io.github.miyu_agent.litemiyu.engine.send
import io.github.miyu_agent.litemiyu.media.Attacher
import io.github.miyu_agent.litemiyu.media.Pic
import io.github.miyu_agent.litemiyu.ui.media.AttachNotices
import io.github.miyu_agent.litemiyu.ui.media.AttachPlus
import io.github.miyu_agent.litemiyu.ui.media.AttachTray
import io.github.miyu_agent.litemiyu.ui.media.ImageViewer
import io.github.miyu_agent.litemiyu.ui.media.LocalMdImages
import io.github.miyu_agent.litemiyu.ui.media.LocalPictureViewer
import io.github.miyu_agent.litemiyu.ui.media.MdImages
import io.github.miyu_agent.litemiyu.ui.media.rememberAttachActions
import io.github.miyu_agent.litemiyu.ui.side.LocalSide
import io.github.miyu_agent.litemiyu.ui.side.SideIcons
import io.github.miyu_agent.litemiyu.ui.side.SidePanel
import io.github.miyu_agent.litemiyu.ui.side.SideSection

/**
 * 对话页（docs/02 第三节的 1）：顶栏、核心退出的提示、消息列表、输入框（两行，docs/02 第二十节）、输入框下面那一行用量；换模型的底部面板，
 * 右侧边栏（docs/02 第十八节）。
 * 内容限宽 720dp 居中（横屏、平板）。
 */
@Composable
fun ChatScreen(
    engine: Engine,
    onOpenDrawer: () -> Unit,
    onOpenSettings: () -> Unit,
    noFileAccess: Boolean,
    onPickDir: () -> Unit,
    onGrantFiles: () -> Unit,
    banner: @Composable () -> Unit = {},
    onBackgroundHelp: () -> Unit = {},
    attacher: Attacher? = null,
    sharedRoot: String? = null,
    sessionsOpen: Boolean = false,
    menuDot: Boolean = false,
) {
    val s by engine.open.collectAsState()
    val side = LocalSide.current
    val queue by engine.queue.collectAsState()
    val core by engine.core.collectAsState()
    val c = LocalLm.current
    var sheet by rememberSaveable { mutableIntStateOf(SHEET_NONE) }
    val input = rememberTextFieldState()
    // 每个会话各自的一份：列表滚到哪、跟随器的状态（跟着、钉着、停在长回答的第一行、垫着的空白）、展开了哪几段（[SessionViews]）。
    // 列表的位置只有跟随器一个主人（docs/02 第十一节）
    val views = remember { SessionViews() }
    val view = remember(s.sessionId) { views.of(s.sessionId) }
    val follower = view.follower
    remember { MotionTrace.refresh() }
    // 输入框里没发的字、附件区：一个会话一份，切走时记在原来那个名下，切回来放回去（io.github.miyu_agent.litemiyu.ui.drawer.KeepDraftPerSession）
    KeepDraftPerSession(s.sessionId, input, attacher, engine.drafts)
    // 展开了哪几段、哪几步：键在会话里不重，一个会话一份。
    val open = view.open
    val scope = rememberCoroutineScope()
    val haptics = Haptics.current()
    val canSend = core is CoreStatus.Ready && s.status == SessionStatus.Open && !s.replaying
    // 键盘（docs/02 第八节第 2 条）：点发送、点「立即发送」以后收起；撤回、填命令以后放回输入框、弹出来接着打
    val inputFocus = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val typeAgain: () -> Unit = {
        inputFocus.requestFocus()
        keyboard?.show()
    }
    // 输入框空着时的小提示：只放这台手机上真有的功能（docs/02 第八节第 6 条）
    // 只在这几样变了时重算（流式时会话的状态一直在变，下面那一行不跟着重组）。
    val usage = remember(s.usage, s.sessionUsage, s.compacting, s.replaying, s.sessionId) { UsageFacts.of(s) }
    val shown = usage.cell.let { it.ring != null || it.total != null || it.spent.isNotEmpty() || it.legacyCost != null }
    val tips = remember(attacher != null, s.model != null, shown, s.commands) {
        Tips.available(TipFacts(attach = attacher != null, model = s.model != null, usage = shown, drawerSwipe = true, commands = s.commands.map { it.name }))
    }
    val hint = rememberTip(input, tips)
    // 换工作目录是在新目录里开新会话：只有空会话能换（「＋」菜单和「这个会话」面板同一条规矩）
    val canChangeDir = s.untouched(s.items.isEmpty()) && !s.running && s.status == SessionStatus.Open
    // 附件（docs/02 第七节第 6、7 条）：附件区、全屏看图、回答里的图要的几样。
    val drafts by (attacher?.drafts ?: emptyDrafts).collectAsState()
    var viewing by remember { mutableStateOf<Pic?>(null) }
    // 提供给下面的值要是同一个实例：static 的 CompositionLocal 换了值，整个下面都要重组（流式时每 50 毫秒）。
    val openViewer: (Pic) -> Unit = remember { { viewing = it } }
    val settings by engine.settings.state.collectAsState()
    val pending by engine.pending.collectAsState()
    // 确认的倒计时要核心配置的等多久（litemiyu/settings 里的 permission.confirm.timeout）：有确认在等、还没取过就取一次
    val confirming = pending.any { it is Pending.Permission }
    LaunchedEffect(confirming) { if (confirming && settings.items == null) engine.settings.loadItems() }
    val hasPictures = drafts.any { (it as? Attacher.Draft.Ready)?.attachment is Attachment.Picture || (it as? Attacher.Draft.Working)?.picture == true }
    // 带着图时要知道这个会话当前的模型看不看得了图（providers/list 的 images、vision，核心给的；docs/02 第十四节第 8 条）：每次带上图、
    // 换了模型都让核心刷新这一家的资料再重读（原来只在第一次带图时取一次，之后一直用那一份：目录后来取到了、换了模型都不跟）
    val current = s.model?.currentValue
    LaunchedEffect(hasPictures, current) {
        if (!hasPictures) return@LaunchedEffect
        if (settings.providers == null) engine.settings.loadProviders()
        current?.let(::providerOf)?.let { engine.settings.refreshQuietly(listOf(it)) }
    }
    val visionHint = if (hasPictures) VisionHint.of(s.model?.currentValue, settings.providers) else VisionHint.None
    val mdImages = remember(s.cwd, sharedRoot, attacher) {
        attacher?.let { a -> MdImages(s.cwd, listOfNotNull(s.cwd, sharedRoot), a.web, a::loadWeb) }
    }
    val context = LocalContext.current
    // 别的应用分享来的字：接在输入框里已有的字后面（不发）。
    // 分享来的时候会新起一个 Activity 盖在原来的上面：只有在前台的那一个拿走这段字（底下停着的那一个也还在组合）。
    val sharedText by (attacher?.text ?: emptyText).collectAsState()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val lifeState by lifecycle.currentStateFlow.collectAsState()
    val resumed = lifeState.isAtLeast(Lifecycle.State.RESUMED)
    LaunchedEffect(sharedText, resumed) {
        if (!resumed) return@LaunchedEffect
        val t = attacher?.takeText() ?: return@LaunchedEffect
        val now = input.text.toString()
        input.setTextAndPlaceCursorAtEnd(if (now.isBlank()) t else "$now\n$t")
    }
    // 正文里点了本机的文件：出「用别的应用打开」「分享」；别的地址照旧交给系统。
    var fileActions by remember { mutableStateOf<String?>(null) }
    val platformUris = LocalUriHandler.current
    val uris = remember(s.cwd, sharedRoot, platformUris) {
        LocalFileUriHandler(s.cwd, listOfNotNull(s.cwd, sharedRoot), platformUris) { fileActions = it }
    }

    // 对话页上一直在动的小动画（运行状态行、时间线）共用一块表：屏幕上不管几处在动，每秒只多出这一块表的那几拍
    val animClock = LocalAnimClock.current ?: rememberAnimClock()
    // 复制、编辑、重做（docs/02 第十二节）；撤回以后放回来的话（下面一行）
    // 编辑你说过的一句（[Editor]，终端 /edit：框里改、发送时才撤回、能取消）
    val editor = rememberEditor(engine, s.editing != null, input, attacher, follower, typeAgain)
    val turnActions = rememberTurnActions(engine, s, core, editor, follower)
    val restore = (core as? CoreStatus.Ready)?.restore == true
    TakeBackEffect(engine, s.sessionId, input, attacher, typeAgain, restoreRow = restore, onUndoFailed = follower::forget)
    RestoredEffect(engine, s.sessionId, input)
    val justOpened = rememberJustOpened(s.sessionId)
    // 后台命令和子代理（ChatJobs.kt，docs/02 第十六节）：状态行的入口、正文里的口子、面板；换了会话面板收起
    var jobFocus by rememberSaveable { mutableStateOf<String?>(null) }
    val jobs = rememberJobs(engine, s, core) { focus -> jobFocus = focus; sheet = SHEET_JOBS }
    LaunchedEffect(s.sessionId) { if (sheet == SHEET_JOBS) sheet = SHEET_NONE }
    CompositionLocalProvider(
        LocalJobs provides jobs,
        LocalTurnActions provides turnActions,
        LocalPictureViewer provides openViewer,
        LocalMdImages provides mdImages,
        LocalUriHandler provides uris,
        LocalAnimClock provides animClock,
        LocalIme provides rememberIme(),
        LocalAwaiting provides pending.isNotEmpty(),
        LocalJustOpened provides justOpened,
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                // 底边不在这里让：键盘和导航条由最下面那一块（[UnderKeyboard]）让，键盘弹出时盖住输入框下面那一行
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(
                Modifier
                    .widthIn(max = 720.dp)
                    .fillMaxSize(),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().height(56.dp)) {
                    IconButton(onClick = onOpenDrawer, modifier = Modifier.testTag("menu")) {
                        Icon(LmIcons.Menu, stringResource(R.string.open_drawer), tint = c.text)
                        if (menuDot) MenuDot()
                    }
                    Text(
                        s.title ?: stringResource(R.string.untitled),
                        color = c.text,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(
                        onClick = { side?.open() },
                        enabled = s.sessionId != null && side != null,
                        modifier = Modifier.testTag("side_open"),
                    ) {
                        Icon(SideIcons.PanelRight, stringResource(R.string.side_open), tint = c.text)
                    }
                }
                CoreBanner(core, onRestart = engine::restart, onHelp = onBackgroundHelp)
                // 对话、提示、运行状态行、附件区叠在一格里：命令列表浮在它们上面、贴着输入框，不推正文（docs/02 第八节第 7 条）
                Box(Modifier.weight(1f)) {
                    Column(Modifier.fillMaxSize()) {
                        Box(Modifier.weight(1f)) {
                            val status = s.status
                            when {
                                status is SessionStatus.NoModel -> NoModel(status.detail, onOpenSettings)
                                status is SessionStatus.Failed -> CenterNote(stringResource(R.string.open_failed, status.message))
                                status is SessionStatus.LoadFailed -> LoadFailedNote(status, onRetry = engine::retryLoad)
                                // 载入会话：历史放完以前只显示「正在载入」（Engine 放完一次交出去）。
                                s.replaying && core is CoreStatus.Ready -> CenterNote(stringResource(R.string.replaying), working = true)
                                // 换了会话整个列表重建（直接到位、没有进场的过渡），跟随器和列表的位置是那个会话自己的。撤光了所有轮的
                                // 也画列表：正文底下那一行「已撤回 · 恢复」、压缩那一行在列表里（h48 实测撤光以后恢复的入口跟着空列表没了）
                                s.items.isNotEmpty() || (s.restorable != null && restore) || s.compacting != null -> key(view) { MessageList(
                                    s.items, engine.live, s.cwd, s.running, follower, open, compacting = s.compacting,
                                    restorable = s.restorable.takeIf { restore }, onRestore = engine::restore,
                                ) }
                                core is CoreStatus.Starting -> CenterNote(stringResource(R.string.core_starting))
                                status == SessionStatus.Opening -> CenterNote(stringResource(R.string.opening_session))
                                // 空会话什么都不显示（docs/02 第八节第 2 条）；换工作目录、授权文件访问在「这个会话」的面板和输入框的「＋」里
                                else -> Unit
                            }
                        }
                        s.error?.let { err ->
                            Text(
                                err,
                                color = c.error,
                                style = SmallStyle,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable(onClickLabel = stringResource(R.string.dismiss)) { engine.dismissError() }
                                    .padding(horizontal = 16.dp, vertical = 8.dp),
                            )
                        }
                        ChatDock(engine, s, queue, input, attacher, editor, banner, typeAgain, onSendNow = {
                            focusManager.clearFocus()
                            keyboard?.hide()
                        })
                        if (attacher != null) AttachTray(drafts, visionHint, onRemove = attacher::remove)
                    }
                    CommandOverlay(
                        input,
                        s.commands,
                        onPick = { cmd ->
                            input.setTextAndPlaceCursorAtEnd(CommandMenu.fill(cmd))
                            typeAgain()
                        },
                        // 和输入框的框一样宽
                        modifier = Modifier.align(Alignment.BottomStart).padding(start = 12.dp, end = 12.dp, bottom = 6.dp),
                    )
                }
                // 确认、提问的抽屉占着输入区的位置（docs/02 第九节）：开着时不画输入框、加号、发送键，框里打了一半的字留着
                AskSlot(pending.firstOrNull(), composer = {
                    Composer(
                        input = input,
                        running = s.running,
                        canSend = canSend,
                        attached = drafts.isNotEmpty(),
                        hint = hint,
                        focus = inputFocus,
                        onSend = {
                            haptics.press()
                            val files = attacher?.take()
                            val editing = s.editing
                            if (files == null && attacher != null) {
                                Toast.makeText(context, R.string.attach_still_working, Toast.LENGTH_SHORT).show()
                            } else if (editing != null) {
                                // 编辑好了：发送时才撤回，撤不成的字放回框里（[Editor.send]）
                                editor.send(input.text.toString().trim(), files.orEmpty(), editing)
                                input.clearText()
                            } else if (engine.send(input.text.toString().trim(), files.orEmpty())) {
                                input.clearText()
                            } else {
                                attacher?.restore(files.orEmpty())
                            }
                        },
                        onStop = {
                            haptics.press()
                            engine.cancel()
                        },
                        leading = {
                            if (attacher != null) {
                                AttachPlus(
                                    rememberAttachActions(attacher, s.cwd),
                                    canChangeDir = canChangeDir,
                                    onChangeDir = onPickDir,
                                    showGrant = noFileAccess,
                                    onGrant = onGrantFiles,
                                    onUndoLast = if (turnActions.enabled && turnActions.editable.isNotEmpty() && s.editing == null) engine::undoLast else null,
                                    onJump = { side?.open(SideSection.JUMPS) },
                                    onEdits = { side?.open(SideSection.FILES) },
                                )
                            }
                        },
                        model = {
                            ModelButton(s.modelOption, effortLabel(s), onClick = { sheet = SHEET_MODEL; engine.refreshModelFacts() })
                        },
                    )
                }, drawer = { p ->
                    AskingDrawer(
                        p,
                        timeoutSec = AskTimer.timeoutOf(settings.items),
                        // 会话列表开着时返回键是收起它（App 的），不是取消
                        backEnabled = !sessionsOpen && side?.target != true,
                        onQuestion = { id, content -> haptics.press(); engine.answerQuestion(id, content) },
                        onPermission = { id, option -> haptics.press(); engine.answerPermission(id, option) },
                        onStop = { haptics.press(); engine.cancel() },
                    )
                })
                // 输入框下面那一行用量（docs/02 第二十节）：点了开右侧边栏的「用量」；键盘弹出时被键盘盖住
                val compact = remember(engine) { { engine.send("/compact"); Unit } }
                UnderKeyboard {
                    UsageLine(usage, onOpen = { side?.open(SideSection.USAGE) }, onCompact = compact,
                        jobs = jobs?.badge, onJobs = { jobFocus = null; sheet = SHEET_JOBS })
                }
            }
        }
    }
    if (sheet == SHEET_JOBS) s.sessionId?.let { JobsSheet(engine, it, s.running, jobFocus) { sheet = SHEET_NONE } }
    viewing?.let { ImageViewer(it) { viewing = null } }
    fileActions?.let { FileActions(it) { fileActions = null } }
    if (attacher != null) AttachNotices(attacher)

    ChatSheets(sheet, s, onPick = { k, v -> haptics.tick(); engine.setOption(k, v) }, onClose = { sheet = SHEET_NONE })
    if (side != null) {
        SidePanel(side, engine, follower, canChangeDir, noFileAccess, onJump = remember(follower) {
            { key -> scope.launch { follower.jumpTo(engine.open.value.items, key) } }
        }, onPickDir = onPickDir, onGrantFiles = onGrantFiles)
    }
}

private val emptyText = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)
private val emptyDrafts = kotlinx.coroutines.flow.MutableStateFlow<List<Attacher.Draft>>(emptyList())
