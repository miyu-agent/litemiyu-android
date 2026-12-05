package io.github.miyu_agent.litemiyu.ui.chat

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import io.github.miyu_agent.litemiyu.R
import io.github.miyu_agent.litemiyu.acp.AvailableCommand
import io.github.miyu_agent.litemiyu.acp.ConfigOption
import io.github.miyu_agent.litemiyu.engine.AppRun
import io.github.miyu_agent.litemiyu.engine.OptionPick
import io.github.miyu_agent.litemiyu.engine.refreshModelFacts
import io.github.miyu_agent.litemiyu.engine.rename
import io.github.miyu_agent.litemiyu.engine.Engine
import io.github.miyu_agent.litemiyu.engine.MenuCommand
import io.github.miyu_agent.litemiyu.engine.NewWith
import io.github.miyu_agent.litemiyu.engine.OnboardingPlan
import io.github.miyu_agent.litemiyu.engine.OpenSession
import io.github.miyu_agent.litemiyu.engine.SlashCommands
import io.github.miyu_agent.litemiyu.engine.SlashLine
import io.github.miyu_agent.litemiyu.engine.newSession
import io.github.miyu_agent.litemiyu.engine.stopEverything
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 命令列表里的全部：核心报的加上应用自己办的，合在一张表里（[SlashCommands.merge]；docs/02 第八节第 7 条）。应用自己办的那几条的说明
 * 照终端的清单（`strings_commands.xml`）。
 */
@Composable
fun rememberMenuCommands(core: List<AvailableCommand>): List<MenuCommand> {
    val res = LocalContext.current.resources
    // 界面语言换了（Activity 重建、configuration 变了）跟着重算：拿一条字当键
    val lang = stringResource(R.string.cmd_stop)
    return remember(core, lang) {
        SlashCommands.merge(core) { run ->
            when (run) {
                AppRun.STOP -> res.getString(R.string.cmd_stop) to null
                AppRun.RENAME -> res.getString(R.string.cmd_rename) to null
                AppRun.NEW -> res.getString(R.string.cmd_new) to null
                AppRun.SESSIONS -> res.getString(R.string.cmd_sessions) to null
                AppRun.JUMP -> res.getString(R.string.cmd_jump) to null
                AppRun.FILES -> res.getString(R.string.cmd_files) to null
                AppRun.MODEL -> res.getString(R.string.cmd_model) to res.getString(R.string.cmd_model_arg)
                AppRun.EFFORT -> res.getString(R.string.cmd_effort) to res.getString(R.string.cmd_effort_arg)
                AppRun.CONFIG -> res.getString(R.string.cmd_config) to null
                AppRun.STATUS -> res.getString(R.string.cmd_status) to null
                AppRun.COPY -> res.getString(R.string.cmd_copy) to null
            }
        }
    }
}

/**
 * 命令要开的、对话页上已有的入口（ChatScreen 给）：会话抽屉、设置页、底部面板（模型、这个会话的状态、跳转消息）、右侧边栏的「文件修改」、
 * 复制到剪贴板。
 */
class SlashUi(
    val openDrawer: () -> Unit,
    val openSettings: () -> Unit,
    val openSheet: (Int) -> Unit,
    val openFiles: () -> Unit,
    val copy: (String) -> Unit,
)

/**
 * 点发送时输入框里的字是不是命令（终端 `app/keys.rs` 的 `submit`、`run`）。交回真的是这里办了（应用自己办的命令、没有这条命令），
 * 交回假的照常当一句话发（核心报的命令也是：照旧经 `session/prompt` 交给核心）。
 *
 * 应用自己办的命令不发给核心、不进时间线、不排队：一轮在跑时也当场办（终端的命令都在界面线程上当场办）。办了的清掉输入框，附件区
 * 不动；没有这条命令的说「命令不存在」，字留在框里（miyu-web 的 `'keep'`），键盘弹回来接着改。
 */
class SlashRunner(
    private val engine: Engine,
    private val context: Context,
    private val scope: CoroutineScope,
    private val input: TextFieldState,
    private val typeAgain: () -> Unit,
    private val ui: SlashUi,
) {
    fun run(text: String, commands: List<MenuCommand>, s: OpenSession, jobsRunning: Int): Boolean =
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
                    // 下面这几条都等于对话页上已有的一个入口，一轮在跑时也当场开（同终端）
                    AppRun.RENAME -> s.sessionId?.let { engine.rename(it, OptionPick.retitle(line.words)) }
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
            } ?: false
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
     * `/new`：同抽屉里的「新会话」（[newSession]，别的会话在跑也照开，原来那一轮接着跑）。后面写了预设名的照终端认：没有这个预设的说
     * 「没有预设「…」」；写的就是默认预设的照开；别的预设手机上开不了（ACP 开会话指定不了预设），说一句在哪里改默认预设。
     */
    private fun new(words: String?) {
        if (words == null) return engine.newSession()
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
     * `/model`、`/effort`：不写字的开模型面板（思考程度也在里面）；写了的照终端直接换（[OptionPick]，`/model` 换了同时设为默认，同面板里点），
     * 对不上、几个都对得上的开面板（终端这时开列表、把字放进搜索；手机上的面板这一趟不带搜索的字）。
     */
    private fun option(s: OpenSession, id: String, words: String?) {
        val opt = s.options.firstOrNull { it.id == id } as? ConfigOption.Select
        val value = words?.let { w -> opt?.let { if (id == ConfigOption.MODEL) OptionPick.model(w, it.options) else OptionPick.effort(w, it.options) } }
        if (value != null) {
            engine.setOption(id, value)
        } else {
            ui.openSheet(SHEET_MODEL)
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

    /** 回执、出错的话：用应用里已有的那种短暂的提示（同 `/loop` 的回执，ChatJobs.kt）。 */
    private fun say(text: String, long: Boolean = false) =
        Toast.makeText(context, text, if (long) Toast.LENGTH_LONG else Toast.LENGTH_SHORT).show()
}

@Composable
fun rememberSlashRunner(engine: Engine, input: TextFieldState, typeAgain: () -> Unit, ui: SlashUi): SlashRunner {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    return remember(engine, input, context, ui) { SlashRunner(engine, context, scope, input, typeAgain, ui) }
}
