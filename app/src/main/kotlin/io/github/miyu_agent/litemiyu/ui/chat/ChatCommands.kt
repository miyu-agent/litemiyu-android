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
import io.github.miyu_agent.litemiyu.engine.AppRun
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
    val stop = stringResource(R.string.cmd_stop)
    val new = stringResource(R.string.cmd_new)
    return remember(core, stop, new) {
        SlashCommands.merge(core) { run ->
            when (run) {
                AppRun.STOP -> stop to null
                AppRun.NEW -> new to null
            }
        }
    }
}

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
                NewWith.OnlyDefault -> say(context.getString(R.string.cmd_new_default_only))
            }
        }
    }

    /** 回执、出错的话：用应用里已有的那种短暂的提示（同 `/loop` 的回执，ChatJobs.kt）。 */
    private fun say(text: String) = Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
}

@Composable
fun rememberSlashRunner(engine: Engine, input: TextFieldState, typeAgain: () -> Unit): SlashRunner {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    return remember(engine, input, context) { SlashRunner(engine, context, scope, input, typeAgain) }
}
