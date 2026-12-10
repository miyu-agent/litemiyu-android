package io.github.miyu_agent.litemiyu.ui.chat

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import io.github.miyu_agent.litemiyu.ui.flash.Flash
import io.github.miyu_agent.litemiyu.ui.WindowFit
import io.github.miyu_agent.litemiyu.ui.Haptics
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.Icon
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
import io.github.miyu_agent.litemiyu.engine.backToMain
import io.github.miyu_agent.litemiyu.ui.asking.AskSlot
import io.github.miyu_agent.litemiyu.ui.asking.AskingDrawer
import io.github.miyu_agent.litemiyu.engine.refreshModelFacts
import io.github.miyu_agent.litemiyu.engine.SessionStatus
import io.github.miyu_agent.litemiyu.engine.pictureLimits
import io.github.miyu_agent.litemiyu.engine.retryLoad
import io.github.miyu_agent.litemiyu.engine.restore
import io.github.miyu_agent.litemiyu.engine.loadOlder
import io.github.miyu_agent.litemiyu.engine.undoLast
import io.github.miyu_agent.litemiyu.ui.drawer.KeepDraftPerSession
import io.github.miyu_agent.litemiyu.ui.theme.LocalLm
import kotlinx.coroutines.launch
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.zIndex
import androidx.compose.ui.platform.LocalUriHandler
import io.github.miyu_agent.litemiyu.ui.media.FileActions
import io.github.miyu_agent.litemiyu.ui.media.LocalFileUriHandler
import io.github.miyu_agent.litemiyu.engine.Attachment
import io.github.miyu_agent.litemiyu.engine.VisionHint
import io.github.miyu_agent.litemiyu.engine.providerOf
import io.github.miyu_agent.litemiyu.engine.send
import io.github.miyu_agent.litemiyu.media.Attacher
import io.github.miyu_agent.litemiyu.ui.media.DropHint
import io.github.miyu_agent.litemiyu.ui.media.rememberAttachReceiver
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
import io.github.miyu_agent.litemiyu.ui.side.SideCard

/**
 * 对话页（docs/02 第三节的 1）：顶栏、核心退出的提示、消息列表、输入框（两行，docs/02 第二十节）、输入框下面那一行用量；换模型、
 * 这个会话的状态（点用量那一行）两个底部面板，右侧边栏（后台任务、文件修改，docs/02 第十八节）和从它点进去的后台命令输出页。
 * 对话那一列限宽 [ChatFit.columnMax]（一行约 45 个汉字）居中（平板、大窗口），顶栏铺满整宽。
 */
@Composable
fun ChatScreen(
    engine: Engine,
    onOpenDrawer: () -> Unit,
    onOpenSettings: () -> Unit,
    /** 去选默认的对话模型（设置里那一页）。 */
    onPickDefault: () -> Unit = onOpenSettings,
    /** 去添加供应商（一个能用的模型都没有时，出错那一行、换模型的面板上的那一步，[ModelFix]）。 */
    onAddProvider: () -> Unit = onOpenSettings,
    noFileAccess: Boolean,
    onPickDir: () -> Unit,
    onGrantFiles: () -> Unit,
    banner: @Composable () -> Unit = {},
    onBackgroundHelp: () -> Unit = {},
    attacher: Attacher? = null,
    sharedRoot: String? = null,
    sessionsOpen: Boolean = false,
    menuDot: Boolean = false,
    views: SessionViews = remember { SessionViews() },
) {
    val s by engine.open.collectAsState()
    val side = LocalSide.current
    val queue by engine.queue.collectAsState()
    val core by engine.core.collectAsState()
    val c = LocalLm.current
    var sheet by rememberSaveable { mutableIntStateOf(SHEET_NONE) }
    // `/model 名字` 对不上时模型面板的搜索里放的字（ChatCommands.kt）
    var modelQuery by rememberSaveable { mutableStateOf("") }
    val input = rememberTextFieldState()
    // 每个会话各自的一份：列表滚到哪、跟随器的状态（跟着、钉着、停在长回答的第一行、垫着的空白）、展开了哪几段（[SessionViews]，
    // 放在 Application 里：页面重建了也在，docs/02 第二十七节）。列表的位置只有跟随器一个主人（docs/02 第十一节）
    val view = remember(s.sessionId, s.trims) { views.of(s.sessionId, s.trims) }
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
        // 键盘要弹出来了：这几帧里那一叠让出来的先垫着、等键盘吃（[keyboardComing]），正文不先往下再被键盘顶上去
        follower.keyboardComing()
        inputFocus.requestFocus()
        keyboard?.show()
    }
    // 输入框空着时的小提示：只放这台手机上真有的功能（docs/02 第八节第 6 条）
    // 只在这几样变了时重算（流式时会话的状态一直在变，下面那一行不跟着重组）。
    val usage = remember(s.usage, s.sessionUsage, s.compacting, s.replaying, s.sessionId) { UsageFacts.of(s) }
    val shown = usage.cell.let { it.ring != null || it.total != null || it.spent.isNotEmpty() || it.legacyCost != null }
    val kid = s.agent != null // 子代理那一页（只发字，没有「＋」、模型、命令）不提那几样
    val tips = remember(attacher != null, s.model != null, shown, s.commands, kid) {
        Tips.available(TipFacts(attach = attacher != null && !kid, model = s.model != null && !kid, usage = shown, drawerSwipe = true, commands = if (kid) emptyList() else s.commands.map { it.name }))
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
    // 别的应用分享来的字，粘贴、输入法送的图、拖进来的（docs/02 第七节第 6 条「别的路」）：整页一个入口，落到附件区（[AttachReceiver]）
    val receiver = attacher?.let { rememberAttachReceiver(it, input, s.cwd) }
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
    PeekLifecycle(engine, s.agent != null)
    val justOpened = rememberJustOpened(s.sessionId)
    // 后台命令和子代理（ChatJobs.kt，docs/02 第十六节）：用量那一行的入口、正文里的口子。点到一条后台命令开它的输出页（[JobOutputPage]，
    // 原来是后台面板里展开那一行），没指名的开右侧边栏、滚到「后台任务」那张卡。都是主会话的（看着子代理时是派它的那个会话）
    val pages = rememberSidePages()
    val jobs = rememberJobs(engine, s, core) { focus ->
        val main = s.agent?.parent ?: s.sessionId
        if (focus != null && main != null) pages.output(main, focus) else side?.open(SideCard.TASKS)
    }
    // 命令列表：核心报的和应用自己办的合在一张表里；点发送时先认命令（ChatCommands.kt，docs/02 第八节第 7 条）
    val commands = rememberMenuCommands(s.commands, core).takeUnless { kid }.orEmpty()
    val copier = io.github.miyu_agent.litemiyu.ui.rememberCopier()
    val slashUi = remember(side, onOpenDrawer, onOpenSettings, copier) {
        SlashUi(onOpenDrawer, onOpenSettings, openSheet = { sheet = it }, openModels = { q, effort -> modelQuery = q; sheet = if (effort) SHEET_EFFORT else SHEET_MODEL },
            openFiles = { side?.open(SideCard.FILES) }, copy = copier)
    }
    val slash = rememberSlashRunner(engine, input, attacher, typeAgain, slashUi)
    CompositionLocalProvider(
        LocalJobs provides jobs,
        LocalModelFix provides rememberModelFix(s, openModels = { sheet = SHEET_MODEL; engine.refreshModelFacts() }, addProvider = onAddProvider),
        LocalPeers provides rememberPeers(engine),
        LocalTurnActions provides (if (s.agent != null) ReadOnlyTurns else turnActions),
        LocalPictureViewer provides openViewer,
        LocalMdImages provides mdImages,
        LocalUriHandler provides uris,
        LocalAnimClock provides animClock,
        LocalIme provides rememberIme(),
        LocalAwaiting provides pending.isNotEmpty(),
        LocalJustOpened provides justOpened,
        LocalPictureLimits provides core.pictureLimits(),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                // 底边不在这里让：键盘和导航条由最下面那一块（[UnderKeyboard]）让，键盘弹出时盖住输入框下面那一行
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                .then(receiver?.modifier ?: Modifier),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                // 矮窗口里键盘开着（横屏打字）：顶栏让出来，输入框上面还看得见两行正文；键盘收了顶栏回来（docs/02 第二十八节第 1 条）。
                // 跟着键盘一起收、一起回来（[KeyboardYield]），正文不一下子跳上去。顶栏铺满整宽，下面那一列（正文到用量那一行）照可读性限宽居中（[ChatFit.columnMax]，第 5 条）
                KeyboardYield(WindowFit.short()) {
                    ChatTopBar(s, menuDot, side, jobs?.running ?: 0, onOpenDrawer, onBack = engine::backToMain)
                }
                Column(
                    Modifier
                        .weight(1f)
                        .widthIn(max = ChatFit.columnMax(LocalDensity.current))
                        .fillMaxWidth(),
                ) {
                CoreBanner(core, onRestart = engine::restart, onHelp = onBackgroundHelp)
                // 对话、提示、运行状态行、附件区叠在一格里：命令列表浮在它们上面、贴着输入框，不推正文（docs/02 第八节第 7 条）
                BoxWithConstraints(Modifier.weight(1f)) {
                    // 矮窗口（横屏、分屏、键盘开着）：消息列表至少留三行正文的高，输入框上面那一叠放不下时在它自己的范围里滚
                    // （docs/02 第二十八节第 1 条；只加这一层，那一叠平常的排法不动）
                    val stackMax = ChatFit.stackMax(maxHeight, LocalDensity.current, tray = WindowFit.short() && drafts.isNotEmpty())
                    Column(Modifier.fillMaxSize()) {
                        Box(Modifier.weight(1f)) {
                            val status = s.status
                            when {
                                // 旧核心没有默认的对话模型时开不了、读不出会话，给一步去选（[SettingsState.oldCoreNeedsDefault]）；新核心走到这里的是从没配过、配置读不懂
                                status is SessionStatus.NoModel -> NoModel(status.detail, onOpenSettings, onPickDefault = onPickDefault.takeIf { settings.oldCoreNeedsDefault })
                                status is SessionStatus.Failed -> CenterNote(stringResource(R.string.open_failed, status.message))
                                status is SessionStatus.LoadFailed -> LoadFailedNote(
                                    status,
                                    onRetry = engine::retryLoad,
                                    onPickDefault = onPickDefault.takeIf { !status.missing && settings.oldCoreNeedsDefault },
                                )
                                // 载入会话：历史放完以前只显示「正在载入」（Engine 放完一次交出去）。
                                s.replaying && core is CoreStatus.Ready -> CenterNote(stringResource(R.string.replaying), working = true)
                                // 换了会话整个列表重建（直接到位、没有进场的过渡），跟随器和列表的位置是那个会话自己的。撤光了所有轮的
                                // 也画列表：正文底下那一行「已撤回 · 恢复」、压缩那一行在列表里（h48 实测撤光以后恢复的入口跟着空列表没了）
                                s.items.isNotEmpty() || s.running || (s.restorable != null && restore) || s.compacting != null -> key(view) { MessageList(
                                    s.items, engine.live, s.cwd, s.running, follower, open, compacting = s.compacting,
                                    restorable = s.restorable.takeIf { restore }, onRestore = engine::restore, older = s.older, onOlder = engine::loadOlder,
                                ) }
                                core is CoreStatus.Starting -> CenterNote(stringResource(R.string.core_starting))
                                status == SessionStatus.Opening -> CenterNote(stringResource(R.string.opening_session))
                                // 空会话什么都不显示（docs/02 第八节第 2 条）；换工作目录、授权文件访问在「这个会话」的面板和输入框的「＋」里
                                else -> Unit
                            }
                        }
                        // 放不下时在自己的范围里滚。平常贴着输入框那一头（附件区、排着的话）露着，往上滚看上面的；矮窗口里停在上头，
                        // 运行状态行（「立即发送」、循环那一格）先看得见，附件区缩成一行小图跟在下面（[AttachTray]，docs/02 第二十八节第 1 条）
                        // 换了矮不矮（转屏、分屏拖动）从那一头重新开始：两种的滚动值方向相反
                        val shortStack = WindowFit.short()
                        val stackScroll = remember(shortStack) { ScrollState(0) }
                        // 矮窗口里贴了图、文件：那一叠滚到底，附件区露出来（[RevealTray]）
                        val revealTray = revealTray(shortStack && drafts.isNotEmpty(), drafts.size, stackMax)
                        Column(Modifier.heightIn(max = stackMax).verticalScroll(stackScroll, reverseScrolling = !shortStack).testTag("chat_stack")) {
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
                        if (attacher != null) AttachTray(drafts, visionHint, onRemove = attacher::remove, modifier = revealTray)
                        }
                    }
                    CommandOverlay(
                        input,
                        commands,
                        onPick = { cmd ->
                            input.setTextAndPlaceCursorAtEnd(CommandMenu.fill(cmd))
                            typeAgain()
                        },
                        // 和输入框的框一样宽；不高过这一格（键盘开着、横屏时矮）
                        modifier = Modifier.align(Alignment.BottomStart).padding(start = 12.dp, end = 12.dp), room = maxHeight,
                    )
                }
                // 提问的抽屉占着输入区的位置（docs/02 第九节）：开着时不画输入框、加号、发送键，框里打了一半的字留着
                AskSlot(pending.firstOrNull(), composer = {
                    // 在看子代理的对话：能说话的往它说、停止键打断它这一轮，不能的只读（ChatAgents.kt）
                    if (s.agent != null) AgentInput(engine, s, input, canSend, inputFocus, hint) else Composer(
                        input = input,
                        running = s.running,
                        canSend = canSend,
                        attached = drafts.isNotEmpty(),
                        hint = hint,
                        focus = inputFocus,
                        onSend = {
                            haptics.press()
                            // 命令先认（ChatCommands.kt）：应用自己办的当场办、不发；附件区不动。编辑一句时不认（照旧整句发）
                            if (s.editing == null && slash.run(input.text.toString().trim(), commands, s, jobs?.running ?: 0, turnActions)) return@Composer
                            val files = attacher?.take()
                            val editing = s.editing
                            if (files == null && attacher != null) {
                                Flash.show(context, R.string.attach_still_working)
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
                                    onJump = { sheet = SHEET_JUMPS },
                                    onEdits = { side?.open(SideCard.FILES) },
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
                        // 会话列表开着时返回键是收起它（App 的），不是取消
                        backEnabled = !sessionsOpen && side?.target != true,
                        onQuestion = { id, content -> haptics.press(); engine.answerQuestion(id, content) },
                        onStop = { haptics.press(); engine.cancel() },
                    )
                },
                    // 画在用量那一行上面（docs/02 第二十八节第 9 条）：用量那一行 32dp、能点，Compose 给读屏的触摸范围照 48dp 往上下各伸 8dp，
                    // 它画在后面就被当成盖住了这一格最下面 8dp，读屏、uiautomator 拿到的抽屉、「取消」「提交」、发送键的框都少 8dp（帮手九十九量到 42dp）。
                    // 这一格在上面以后它伸出来的那一截让给这一格；排版、位置不变，手指点到的照旧是直接点中的那一个
                    modifier = Modifier.zIndex(1f),
                )
                // 输入框下面那一行用量（docs/02 第二十节）：点了开这个会话的状态面板；右端后台任务的入口开右侧边栏、滚到「后台任务」；
                // 键盘弹出时被键盘盖住
                val compact = remember(slash) { { slash.sendCore("/compact") } }
                UnderKeyboard {
                    // 在看子代理：用量是它的，「压缩」发给的是主会话，不给；状态面板写的是主会话的名字、工作区，点了不开
                    // 矮窗口里提问的抽屉开着时这一行让出来（[UsageYield]，docs/02 第二十八节第 6 条）
                    UsageYield(WindowFit.short() && pending.isNotEmpty()) {
                        UsageLine(usage, onOpen = { if (s.agent == null) sheet = SHEET_STATUS }, onCompact = compact.takeIf { s.agent == null },
                            jobs = jobs?.badge, onJobs = { side?.open(SideCard.TASKS) })
                    }
                }
                }
            }
            // 拖着图、文件悬在对话页上时盖一层「把文件拖到这里」
            receiver?.let { DropHint(it.hovering) }
        }
    }
    viewing?.let { ImageViewer(it) { viewing = null } }
    fileActions?.let { FileActions(it) { fileActions = null } }
    if (attacher != null) AttachNotices(attacher)

    ChatSheets(sheet, s, modelQuery, onPick = { k, v -> haptics.tick(); engine.setOption(k, v) }, onClose = { sheet = SHEET_NONE; modelQuery = "" }, onAddProvider = onAddProvider)
    SlashDialogs(slash)
    ChatSide(engine, s, side, pages, follower, sheet, { sheet = it }, canChangeDir, noFileAccess, onPickDir, onGrantFiles)
}

private val emptyDrafts = kotlinx.coroutines.flow.MutableStateFlow<List<Attacher.Draft>>(emptyList())
