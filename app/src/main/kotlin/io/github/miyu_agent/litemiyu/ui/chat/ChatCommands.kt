package io.github.miyu_agent.litemiyu.ui.chat

import android.content.Context
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import io.github.miyu_agent.litemiyu.ui.flash.Flash
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.acp.AvailableCommand
import io.github.miyu_agent.litemiyu.acp.ConfigOption
import io.github.miyu_agent.litemiyu.engine.AppRun
import io.github.miyu_agent.litemiyu.engine.ChatItem
import io.github.miyu_agent.litemiyu.engine.CoreLine
import io.github.miyu_agent.litemiyu.engine.CoreStatus
import io.github.miyu_agent.litemiyu.engine.Engine
import io.github.miyu_agent.litemiyu.engine.MenuCommand
import io.github.miyu_agent.litemiyu.engine.NewWith
import io.github.miyu_agent.litemiyu.engine.OnboardingPlan
import io.github.miyu_agent.litemiyu.engine.OpenSession
import io.github.miyu_agent.litemiyu.engine.OptionPick
import io.github.miyu_agent.litemiyu.engine.Refusal
import io.github.miyu_agent.litemiyu.engine.SlashCommands
import io.github.miyu_agent.litemiyu.engine.SlashLine
import io.github.miyu_agent.litemiyu.engine.SlashTurns
import io.github.miyu_agent.litemiyu.engine.TurnPlan
import io.github.miyu_agent.litemiyu.engine.deleteSessions
import io.github.miyu_agent.litemiyu.engine.loopStopsNow
import io.github.miyu_agent.litemiyu.engine.loopStartsNow
import io.github.miyu_agent.litemiyu.engine.startLoopNow
import io.github.miyu_agent.litemiyu.engine.newSession
import io.github.miyu_agent.litemiyu.engine.refreshModelFacts
import io.github.miyu_agent.litemiyu.engine.rename
import io.github.miyu_agent.litemiyu.engine.restore
import io.github.miyu_agent.litemiyu.engine.send
import io.github.miyu_agent.litemiyu.engine.stopEverything
import io.github.miyu_agent.litemiyu.engine.stopLoop
import io.github.miyu_agent.litemiyu.engine.undoLast
import io.github.miyu_agent.litemiyu.engine.withdraw
import io.github.miyu_agent.litemiyu.engine.newSessionWith
import io.github.miyu_agent.litemiyu.engine.switchPreset
import io.github.miyu_agent.litemiyu.acp.presets
import io.github.miyu_agent.litemiyu.media.Attacher
import io.github.miyu_agent.litemiyu.ui.drawer.RemoveSessionsDialog
import io.github.miyu_agent.litemiyu.ui.sheets.LocalSessionActions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 命令列表里的全部：核心报的加上应用自己办的，合在一张表里（[SlashCommands.merge]；docs/02 第八节第 7 条）。应用自己办的那几条的说明
 * 照终端的清单（`strings_commands.xml`）；这个核心办不了的（不能撤回的旧核心没有 `/undo`、`/redo`、`/edit`、`/restore`）不列。
 */
@Composable
fun rememberMenuCommands(core: List<AvailableCommand>, status: CoreStatus): List<MenuCommand> {
    val res = LocalContext.current.resources
    // 界面语言换了（Activity 重建、configuration 变了）跟着重算：拿一条字当键
    val lang = stringResource(R.string.cmd_stop)
    val ready = status as? CoreStatus.Ready
    val undo = ready?.undo == true
    val restore = ready?.restore == true
    val rename = ready?.rename == true
    // 核心能开会话时指定预设（`presets` ≥ 1）：`/new` 的说明换回终端整句、带参数的提示（docs/01 第二十五节）
    val presets = ready?.presets ?: 0
    return remember(core, lang, undo, restore, rename, presets) {
        SlashCommands.merge(core, has = { SlashCommands.available(it, undo, restore, rename, presets) }) { run ->
            val summary = if (run == AppRun.NEW && presets >= 1) R.string.cmd_new_preset else summaryOf(run)
            res.getString(summary) to when (run) {
                AppRun.MODEL -> res.getString(R.string.cmd_model_arg)
                AppRun.EFFORT -> res.getString(R.string.cmd_effort_arg)
                AppRun.NEW -> if (presets >= 1) res.getString(R.string.cmd_preset_arg) else null
                AppRun.PRESET -> res.getString(R.string.cmd_preset_arg)
                else -> null
            }
        }
    }
}

private fun summaryOf(run: AppRun): Int = when (run) {
    AppRun.UNDO -> R.string.cmd_undo
    AppRun.RESTORE -> R.string.cmd_restore
    AppRun.REDO -> R.string.cmd_redo
    AppRun.EDIT -> R.string.cmd_edit
    AppRun.STOP -> R.string.cmd_stop
    AppRun.RENAME -> R.string.cmd_rename
    AppRun.NEW -> R.string.cmd_new
    AppRun.DELETE -> R.string.cmd_delete
    AppRun.SESSIONS -> R.string.cmd_sessions
    AppRun.JUMP -> R.string.cmd_jump
    AppRun.FILES -> R.string.cmd_files
    AppRun.MODEL -> R.string.cmd_model
    AppRun.EFFORT -> R.string.cmd_effort
    AppRun.CONFIG -> R.string.cmd_config
    AppRun.STATUS -> R.string.cmd_status
    AppRun.COPY -> R.string.cmd_copy
    AppRun.EXPORT -> R.string.cmd_export
    AppRun.PRESET -> R.string.cmd_preset
}

/**
 * 命令要开的、对话页上已有的入口（ChatScreen 给）：会话抽屉、设置页、底部面板（这个会话的状态、跳转消息）、模型面板（[openModels]：
 * 带着搜索的字、或者直接展开思考程度）、右侧边栏的「文件修改」、复制到剪贴板。
 */
class SlashUi(
    val openDrawer: () -> Unit,
    val openSettings: () -> Unit,
    val openSheet: (Int) -> Unit,
    val openModels: (query: String, effort: Boolean) -> Unit,
    val openFiles: () -> Unit,
    val copy: (String) -> Unit,
)

/** 打了 `/delete`、在问的那一句：删的是 [id]（[title] 是它的名字，没有的是 null），[busy] 是它这时有东西在跑（会被停下）。 */
class DeleteAsk(val id: String, val title: String?, val busy: Boolean)

/**
 * 点发送时输入框里的字是不是命令（终端 `app/keys.rs` 的 `submit`、`run`）。交回真的是这里办了（应用自己办的命令、没有这条命令、
 * 一轮在跑时核心报的命令照终端当场答的），交回假的照常当一句话发（核心报的命令也是：照旧经 `session/prompt` 交给核心）。
 *
 * 应用自己办的命令不发给核心、不进时间线、不排队：一轮在跑时也当场办（终端的命令都在界面线程上当场办），终端这时拒的照终端说那一句。
 * 办了的清掉输入框，附件区不动；没有这条命令的说「命令不存在」，字留在框里（miyu-web 的 `'keep'`），键盘弹回来接着改。
 */
class SlashRunner(
    private val engine: Engine,
    private val context: Context,
    private val scope: CoroutineScope,
    private val input: TextFieldState,
    private val attacher: Attacher?,
    private val typeAgain: () -> Unit,
    private val ui: SlashUi,
    private val export: (String) -> Unit,
) {
    /** 打了 `/delete` 在问的那一句（[SlashDialogs] 画）。 */
    var deleting by mutableStateOf<DeleteAsk?>(null)
        private set

    fun run(text: String, commands: List<MenuCommand>, s: OpenSession, jobsRunning: Int, turns: TurnActions): Boolean =
        when (val line = SlashCommands.read(text, commands)) {
            SlashLine.Talk -> false
            SlashLine.Unknown -> {
                say(context.getString(R.string.cmd_unknown))
                typeAgain()
                true
            }
            is SlashLine.Command -> line.command.app?.let { app ->
                input.clearText()
                when (app) {
                    AppRun.STOP -> stop(s, jobsRunning)
                    AppRun.NEW -> new(line.words)
                    AppRun.PRESET -> preset(line.words)
                    AppRun.UNDO, AppRun.RESTORE, AppRun.REDO, AppRun.EDIT, AppRun.DELETE, AppRun.EXPORT -> turn(app, s, jobsRunning, turns)
                    // 下面这几条都等于对话页上已有的一个入口，一轮在跑时也当场开（同终端）
                    // 只打 /rename：照终端说一句用法（主线 MV-3 起不再让 AI 起标题）
                    AppRun.RENAME -> when (val how = OptionPick.retitle(line.words)) {
                        null -> say(context.getString(R.string.rename_usage))
                        else -> s.sessionId?.let { engine.rename(it, how) }
                    }
                    AppRun.SESSIONS -> ui.openDrawer()
                    AppRun.JUMP -> ui.openSheet(SHEET_STATUS_JUMPS)
                    AppRun.FILES -> ui.openFiles()
                    AppRun.MODEL -> option(s, ConfigOption.MODEL, line.words)
                    AppRun.EFFORT -> option(s, ConfigOption.EFFORT, line.words)
                    AppRun.CONFIG -> ui.openSettings()
                    AppRun.STATUS -> ui.openSheet(SHEET_STATUS)
                    AppRun.COPY -> copyLast(s)
                }
                true
            } ?: core(text, s, fromInput = true)
        }

    /** 交给核心的一句命令（用量那一行的「压缩」也走这里）：一轮在跑时照终端（[core]），别的照常发。 */
    fun sendCore(text: String) {
        if (!core(text, engine.open.value, fromInput = false)) engine.send(text)
    }

    /**
     * 核心报的命令一轮在跑时（[SlashCommands.coreLine]）：`/compact`、`/clear` 照终端说「回答进行中：请先中断，或者等待回答完成」，不排，
     * 字留在框里；`/loop off` 当场停掉循环（同输入框上面那一格的「停止循环」，回执照核心的那一句弹）。交回真的是这里办了。
     */
    private fun core(text: String, s: OpenSession, fromInput: Boolean): Boolean =
        when (SlashCommands.coreLine(text, s.commands, s.running || s.reverting, engine.loopStopsNow, engine.loopStartsNow)) {
            CoreLine.SEND -> false
            CoreLine.REFUSE -> {
                say(refusal(Refusal.TURN_RUNNING))
                if (fromInput) typeAgain()
                true
            }
            CoreLine.STOP_LOOP -> {
                if (fromInput) input.clearText()
                s.sessionId?.let { engine.stopLoop(it, evenIfNone = true) }
                true
            }
            // 一轮在跑时 `/loop <要说的话>`：当场开（同终端），你敲的那一句当场进正文，回执照 `/loop` 的回执弹
            CoreLine.START_LOOP -> {
                if (fromInput) input.clearText()
                s.sessionId?.let { engine.startLoopNow(it, text.trim()) }
                true
            }
        }

    /**
     * `/stop`：同终端 `/stop`、右侧边栏的「全部停止」（`_litemiyu/session/stop_all`：这一轮、后台命令、子代理、循环和定时触发），不问；
     * 排着的话留着不发、下次说话时一起发（[io.github.miyu_agent.litemiyu.engine.Hold.STOPPED]）。终端办完不印字（这一轮上写着停下了）；
     * 什么都没有、会话还没说过话的照终端说「没有运行中的任务」。
     */
    private fun stop(s: OpenSession, jobsRunning: Int) {
        val id = s.sessionId ?: return
        val untouched = s.untouched(s.items.isEmpty())
        if (SlashCommands.nothingToStop(s.running || s.reverting, s.loop != null, jobsRunning, untouched)) {
            say(context.getString(R.string.cmd_nothing_to_stop))
        } else {
            engine.stopEverything(id)
        }
    }

    /**
     * `/undo`、`/restore`、`/redo`、`/edit`、`/delete`、`/export`（[SlashTurns]）：各自等于对话页上已有的一个动作，调同一条路
     * （排着的那一条的撤回、加号菜单「撤回上一句」、「已撤回 · 恢复」、收尾行的「重做」、那一句下面的「编辑」、抽屉里的删除、导出的面板）。
     */
    private fun turn(app: AppRun, s: OpenSession, jobsRunning: Int, turns: TurnActions) {
        val facts = SlashTurns.Facts(
            untouched = s.untouched(s.items.isEmpty()),
            running = s.running || s.reverting,
            newestQueued = engine.queue.value.items.lastOrNull()?.id,
            restorable = s.restorable != null,
            redoable = turns.redoFooter != null,
            lastEditable = SlashTurns.lastEditable(s.items),
        )
        when (val plan = SlashTurns.plan(app, facts)) {
            is TurnPlan.Refuse -> say(refusal(plan.why))
            is TurnPlan.Withdraw -> scope.launch { withdrawToInput(engine, plan.id, input, attacher, typeAgain) }
            TurnPlan.Undo -> engine.undoLast()
            TurnPlan.Restore -> engine.restore()
            TurnPlan.Redo -> turns.onRedo()
            is TurnPlan.Edit -> (s.items.firstOrNull { it.key == plan.key } as? ChatItem.User)?.let(turns.onEdit)
            TurnPlan.AskDelete -> s.sessionId?.let { deleting = DeleteAsk(it, s.title, s.running || s.loop != null || jobsRunning > 0) }
            TurnPlan.Export -> s.sessionId?.let(export)
        }
    }

    /** 问过了、确认删：同抽屉里的删除（[deleteSessions]，在跑的先停下；删的是正在看的就开一个新的），照终端当场说「已删除「…」」。 */
    fun confirmDelete(ask: DeleteAsk) {
        deleting = null
        engine.deleteSessions(listOf(ask.id))
        say(context.getString(R.string.cmd_deleted, ask.title ?: context.getString(R.string.untitled)))
    }

    fun cancelDelete() {
        deleting = null
    }

    /**
     * `/new`：同抽屉里的「新会话」（[newSession]，别的会话在跑也照开，原来那一轮接着跑）。后面写了预设名的照终端认：没有这个预设的说
     * 「没有预设「…」」；写的就是默认预设的照开；别的预设手机上开不了（ACP 开会话指定不了预设），说一句在哪里改默认预设。
     */
    private fun new(words: String?) {
        if (words == null) return engine.newSession()
        // 核心能开会话时指定预设：交给核心，不认识的预设照核心的话说（终端「没有预设「…」」）
        if (engine.presets.version >= 1) return engine.newSessionWith(words) { said -> scope.launch { say(said) } }
        scope.launch {
            val st = engine.settings.state.value
            val items = st.items ?: run {
                engine.settings.loadItems()
                withTimeoutOrNull(5_000) { engine.settings.state.first { it.items != null || it.itemsBroken != null } }?.items
            }
            when (val r = SlashCommands.newWith(words, items?.firstOrNull { it.key == OnboardingPlan.PRESET_KEY })) {
                NewWith.Open -> engine.newSession()
                is NewWith.Unknown -> say(context.getString(R.string.cmd_no_preset, r.name))
                NewWith.OnlyDefault -> say(context.getString(R.string.cmd_new_default_only), long = true)
            }
        }
    }

    /**
     * `/preset`（核心能在会话里换预设时才有，docs/02 第三十节）：没写字的开预设的面板；写了名字的照终端 `/preset 名字`（`app/named.rs`）：只对上一个的
     * 照回车办（切换并设为默认，终端 `ARGUMENT_SETS_DEFAULT`），对上多个、都对不上、取不到列表的开面板。
     */
    private fun preset(words: String?) {
        if (words == null) return ui.openSheet(SHEET_PRESET)
        scope.launch {
            val list = engine.client?.let { c -> runCatching { c.presets() }.getOrNull() }
            val hit = list?.let { SlashCommands.presetNamed(words, it) }
            if (hit != null) engine.switchPreset(hit.id, default = true) else ui.openSheet(SHEET_PRESET)
        }
    }

    /**
     * `/model`、`/effort`：写了字、只对上一项的照终端直接换（[OptionPick]，`/model` 换了同时设为默认，同面板里点）。`/model` 没写字的开模型
     * 面板；写的对不上、几个都对得上的开面板、把写的字放进搜索里（终端 `app/models.rs` 的 `list.typed`）。`/effort` 没写、对不上的开面板
     * 并直接展开思考程度的那几档（终端 `app/effort.rs` 开的是思考程度的列表，不带搜索）。
     */
    private fun option(s: OpenSession, id: String, words: String?) {
        val opt = s.options.firstOrNull { it.id == id } as? ConfigOption.Select
        val value = words?.let { w -> opt?.let { if (id == ConfigOption.MODEL) OptionPick.model(w, it.options) else OptionPick.effort(w, it.options) } }
        if (value != null) {
            engine.setOption(id, value)
        } else {
            ui.openModels(if (id == ConfigOption.MODEL) words.orEmpty() else "", id == ConfigOption.EFFORT && s.effort != null)
            engine.refreshModelFacts()
        }
    }

    /**
     * `/copy`：复制最近一轮的回答，照终端说「已复制 N 个字符」；没有的说「没有可复制的回答」。Android 13 起系统复制以后自己在左下角
     * 弹一个预览（模拟器上看到和这一句叠在一起），那时不另说（同一件事说两遍）。
     */
    private fun copyLast(s: OpenSession) {
        val text = OptionPick.lastAnswer(s.items) ?: return say(context.getString(R.string.cmd_nothing_to_copy))
        ui.copy(text)
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.TIRAMISU) {
            say(context.getString(R.string.cmd_copied, text.codePointCount(0, text.length)))
        }
    }

    private fun refusal(why: Refusal): String = context.getString(
        when (why) {
            Refusal.TURN_RUNNING -> R.string.cmd_turn_running
            Refusal.NOTHING_TO_REVERT -> R.string.cmd_nothing_to_revert
            Refusal.NOTHING_TO_UNREVERT -> R.string.cmd_nothing_to_unrevert
            Refusal.NOT_REDOABLE -> R.string.cmd_not_redoable
            Refusal.NOTHING_TO_DELETE -> R.string.cmd_nothing_to_delete
            Refusal.NOTHING_TO_EXPORT -> R.string.cmd_nothing_to_export
        },
    )

    /** 回执、出错的话：用应用里已有的那种短暂的提示（同 `/loop` 的回执，ChatJobs.kt）。 */
    private fun say(text: String, long: Boolean = false) =
        Flash.show(context, text, long)
}

/**
 * 撤回排着的 [id]（点排着的那一条、打 `/undo` 时有排着的）：字放回输入框，框里已经有字的，撤回的放在前面（它是先打的）；附件放回附件区，
 * 键盘弹出来接着打。已经发出去了的什么都不做。
 */
internal suspend fun withdrawToInput(engine: Engine, id: Long, input: TextFieldState, attacher: Attacher?, typeAgain: () -> Unit) {
    val back = engine.withdraw(id) ?: return
    val text = back.text
    val now = input.text.toString()
    if (text.isNotEmpty()) input.setTextAndPlaceCursorAtEnd(if (now.isBlank()) text else "$text\n$now")
    attacher?.restore(back.attachments)
    typeAgain()
}

@Composable
fun rememberSlashRunner(engine: Engine, input: TextFieldState, attacher: Attacher?, typeAgain: () -> Unit, ui: SlashUi): SlashRunner {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // 导出：同抽屉里会话的菜单「导出…」（App 开导出的面板）
    val actions = LocalSessionActions.current
    return remember(engine, input, attacher, context, ui, actions) {
        SlashRunner(engine, context, scope, input, attacher, typeAgain, ui, export = { id -> actions?.export(id) })
    }
}

/** 命令要问的那一句：`/delete` 删这个会话（同抽屉里删会话的确认框，在跑的写明会被停下）。 */
@Composable
fun SlashDialogs(runner: SlashRunner) {
    val ask = runner.deleting ?: return
    RemoveSessionsDialog(
        count = 1,
        busy = if (ask.busy) 1 else 0,
        title = stringResource(R.string.cmd_delete_ask, ask.title ?: stringResource(R.string.untitled)),
        onConfirm = { runner.confirmDelete(ask) },
        onDismiss = runner::cancelDelete,
    )
}
